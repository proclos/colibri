/*
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; version 2 of the License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301  USA
 */

package com.proclos.colibriweb.editors.olap;

import java.util.ArrayList;
import java.util.List;

import org.primefaces.PrimeFaces;

import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.colibriweb.olap.OlapDataRow;
import com.proclos.colibriweb.olap.plan.PlanService;
import com.proclos.colibriweb.olap.plan.PlanService.ValueKind;
import com.proclos.colibriweb.olap.plan.PlanWrite;
import com.proclos.colibriweb.entity.olap.ZeroSupMode;
import com.proclos.etl.core.util.PlanDimension;
import com.proclos.joc.ICellMarkup;
import com.proclos.joc.ICube;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.JocCapability;

import jakarta.faces.context.FacesContext;

/**
 * OLAP planning in the View editor (colibriweb-architecture §3.15): the plan bar, the cell dialog, the copy dialog and
 * taking forecasts over into a planning cube. One per {@link LayoutEditor}, reached in the pages as {@code editor.planning};
 * the editor routes a cell click here while planning is on.
 */
public class ViewPlanning {

    private final LayoutEditor<?> editor;

    ViewPlanning(LayoutEditor<?> editor) {
        this.editor = editor;
    }

    /**
     * The zero suppression the table is calculated with: the View's, but while planning without the columns' (BOTH → ROWS,
     * COLUMNS → NONE), so empty plan variants and periods can be clicked; the View's setting itself stays.
     */
    static ZeroSupMode zeroSupMode(ZeroSupMode mode, boolean planning) {
        if (!planning || mode == null) {
            return mode;
        }
        return switch (mode) {
        case BOTH -> ZeroSupMode.ROWS;
        case COLUMNS -> ZeroSupMode.NONE;
        default -> mode;
        };
    }

    /** A cell clicked: while planning, it opens the take-over dialog (a forecast) or the cell dialog; false when planning is off. */
    boolean onCellClick(OlapDataRow row, int colIndex) {
        if (!Boolean.TRUE.equals(planningEnabled) || !getPlanningAvailable()) {
            return false;
        }
        TakeoverItem forecast = row != null && !row.isSum() ? forecastCell(row, colIndex) : null;
        if (forecast != null) {
            prepareTakeover(List.of(forecast));
        } else {
            preparePlanCell(row, colIndex);
        }
        return true;
    }


    private Boolean planningAvailable;
    private Boolean planHere;
    private Boolean planningEnabled = Boolean.FALSE;
    /** The cell of the plan dialog: its elements in the cube's order; null when none is open. */
    private IElement[] planPath;
    private String planCellLabel;
    private Double planCurrent;
    private Double planValue;
    /** How the cell dialog spreads a total onto its base cells. */
    enum Spread {
        PROPORTIONAL("proportionally (default)"), LIKE_REFERENCE("like a reference (only its cells)"), EVENLY("evenly");

        final String label;

        Spread(String label) {
            this.label = label;
        }

        static Spread of(String name) {
            try {
                return valueOf(name);
            } catch (Exception e) {
                return PROPORTIONAL;
            }
        }
    }

    private String planMode = Spread.PROPORTIONAL.name();
    /** For Spread.LIKE_REFERENCE: the version planned like (the actual element by default) and the period shift in time element names. */
    private String planReference;
    private String planFrom;
    private String planTo;
    private boolean planConsolidated;
    private String planRefusal;
    private List<PlanWrite> planHistory = new ArrayList<>();
    private String copyFrom;
    private String copyTo;
    private Double copyValue = 0.0;
    /** What the number of the cell dialog and of the copy dialog means (PlanService.ValueKind). */
    private String planKind = ValueKind.SET_TO.name();
    private String copyKind = ValueKind.CHANGE_PERCENT.name();
    /** For "change by" and "set to" in the copy dialog: the one measure copied (cubes with a measure dimension). */
    private String copyMeasure;
    /** Copy a version for a period: a time dimension of the cube and its periods (empty dimension: the whole version). */
    private String copyPeriodDimension;
    private String copyPeriodFrom;
    private String copyPeriodTo;

    private static PlanService planService() {
        return io.quarkus.arc.Arc.container().instance(PlanService.class).get();
    }

    private static com.proclos.colibriweb.olap.plan.PlanAccess planAccess() {
        return io.quarkus.arc.Arc.container().instance(com.proclos.colibriweb.olap.plan.PlanAccess.class).get();
    }

    /** Why the planner's dimension access forbids writing {@code path} of {@code cube} (a hidden element or part of a total); null if it doesn't. */
    private String accessRefusal(ICube cube, IElement[] path) {
        return planAccess().refusal(editor.planUser(), editor.planConnection(), cube, path);
    }

    /**
     * Planning is offered: the user may plan, and the cube has a plan dimension or its database has a planning cube (into
     * which the View's forecasts can be taken over).
     */
    public boolean getPlanningAvailable() {
        if (planningAvailable == null) {
            ICube cube = editor.getViewDetail().getSelectedCube();
            planningAvailable = cube != null && editor.mayPlan() && (getPlanHere() || !getTakeoverCubes().isEmpty());
        }
        return planningAvailable;
    }

    /**
     * The View's own cube has a plan dimension and its connection offers planning writes (JocCapability.PLANNING; not on
     * Palo, not on a read-only database): its cells can be written and versions copied.
     */
    public boolean getPlanHere() {
        if (planHere == null) {
            ICube cube = editor.getViewDetail().getSelectedCube();
            planHere = cube != null && cube.supports(JocCapability.PLANNING)
                    && PlanService.planDimension(cube) >= 0;
        }
        return planHere;
    }

    public Boolean getPlanningEnabled() {
        return planningEnabled;
    }

    public void togglePlanning() {
        planningEnabled = !Boolean.TRUE.equals(planningEnabled);
        if (planningEnabled) {
            editor.hideDrillthrough();
        }
        // while planning, empty columns stay (ViewPlanning.zeroSupMode): calculated again
        editor.getViewDetail().setPlanning(planningEnabled);
        editor.refresh();
        PrimeFaces.current().ajax().update("viewForm:viewTable:planBar");
    }

    private static String sessionId() {
        return com.proclos.colibriweb.olap.OlapReadRegistry.currentSessionId();
    }

    private static String userName() {
        return FacesContext.getCurrentInstance().getExternalContext().getRemoteUser();
    }

    /** The real cube element of a view element (the view's elements may be wrappers of an overlay tree); null for a dynamic one. */
    private static IElement cubeElement(IDimension cubeDimension, IElement viewElement) {
        if (viewElement == null) {
            return null;
        }
        ElementWrapper wrapper = new ElementWrapper();
        wrapper.setElement(viewElement);
        if (wrapper.isArteficial()) {
            return null;
        }
        return cubeDimension.getElementByName(viewElement.getName());
    }

    /** The elements of a view cell (filters, the row's, the column's), in the cube's dimension order; null if one is missing. */
    private IElement[] cellPath(OlapDataRow row, int colIndex) {
        ICube cube = editor.getViewDetail().getSelectedCube();
        IDimension[] dims = cube.getDimensions();
        java.util.Map<String, IElement> byDimension = viewElements(row, colIndex);
        IElement[] path = new IElement[dims.length];
        for (int d = 0; d < dims.length; d++) {
            path[d] = cubeElement(dims[d], byDimension.get(dims[d].getName()));
            if (path[d] == null) {
                return null;
            }
        }
        return path;
    }

    /** The view elements of a view cell by dimension name: the filters', the row's and the column's. */
    private java.util.Map<String, IElement> viewElements(OlapDataRow row, int colIndex) {
        java.util.Map<String, IElement> byDimension = new java.util.HashMap<>();
        List<DynamicDimension> filters = new ArrayList<>(editor.getViewDetail().getFilters());
        filters.addAll(editor.getViewDetail().getUnused());
        for (DynamicDimension w : filters) {
            byDimension.put(w.getName(), w.getSelectionHandler().getSelectedFilterElement().getElement());
        }
        List<DynamicDimension> rows = editor.getViewDetail().getRows();
        for (int i = 0; i < rows.size(); i++) {
            // the row's columns: a row dimension can show attribute columns too, so its first column is translated
            byDimension.put(rows.get(i).getName(), row.getElement(row.translateDimensionCoordinate(i)));
        }
        List<DynamicDimension> columns = editor.getViewDetail().getColumns();
        for (int i = 0; i < columns.size(); i++) {
            byDimension.put(columns.get(i).getName(), editor.getViewDetail().getOlapData().get(i).getElement(colIndex));
        }
        return byDimension;
    }

    private void preparePlanCell(OlapDataRow row, int colIndex) {
        planPath = null;
        planRefusal = null;
        planHistory = new ArrayList<>();
        ICube cube = editor.getViewDetail().getSelectedCube();
        if (row == null || row.isSum()) {
            planRefusal = "A sum row of the view can't be written";
        } else {
            IElement[] path = cellPath(row, colIndex);
            if (path == null) {
                planRefusal = "A cell with a dynamic element can't be written";
            } else {
                planPath = path;
                planCellLabel = java.util.Arrays.stream(path).map(IElement::getName).collect(java.util.stream.Collectors.joining(" / "));
                planRefusal = PlanService.refusal(cube, path, editor.mayPlan());
                if (planRefusal == null) {
                    planRefusal = accessRefusal(cube, path);
                }
                if (planRefusal == null) {
                    planRefusal = planService().editedByOther(sessionId(), cube, path);
                }
                planConsolidated = java.util.Arrays.stream(path).anyMatch(e -> e.getChildCount() > 0);
                try {
                    Object v = cube.getCell(path).getValue();
                    planCurrent = v instanceof Number n ? n.doubleValue() : null;
                } catch (Exception e) {
                    planCurrent = null;
                }
                planValue = planCurrent;
                planKind = ValueKind.SET_TO.name();
                if (!getPlanModes(planConsolidated).contains(planMode)) {
                    planMode = Spread.PROPORTIONAL.name();
                }
                planHistory = planService().history(cube.getDatabase().getName(), cube.getName(), path, 5);
                preparePlanReference(cube, path);
            }
        }
        PrimeFaces.current().ajax().update("planDialog");
        PrimeFaces.current().executeScript("PF('planDialog').show()");
    }

    /** Writes the dialog's value into the cell, in the user's edit session. */
    public void applyPlanWrite() {
        if (planPath == null || planValue == null) {
            return;
        }
        try {
            ICube cube = editor.getViewDetail().getSelectedCube();
            String refused = accessRefusal(cube, planPath);
            if (refused != null) {
                throw new PlanService.PlanRefusedException(refused);
            }
            if (isPlanLike()) {
                IElement reference = cube.getDimensions()[PlanService.planDimension(cube)].getElementByName(planReference);
                PlanService.CellsWritten w = planService().writeLikeReference(sessionId(), userName(), editor.mayPlan(), cube,
                        planPath, planValue, kind(planKind), reference, planFrom, planTo);
                editor.info(w.written() + " cell(s) written like " + planReference + (w.cleared() > 0 ? ", " + w.cleared() + " other cell(s) cleared" : "")
                        + (w.unmapped() > 0 ? "; " + w.unmapped() + " cell(s) of the reference have no counterpart here and were left out" : ""));
            } else {
                ICube.PlanWriteMode mode = planConsolidated && Spread.of(planMode) == Spread.EVENLY ? ICube.PlanWriteMode.EQUAL
                        : ICube.PlanWriteMode.PROPORTIONAL;
                planService().writeChange(sessionId(), userName(), editor.mayPlan(), cube, planPath, planValue, kind(planKind), mode);
            }
            PrimeFaces.current().executeScript("PF('planDialog').hide()");
            editor.refresh();
            PrimeFaces.current().ajax().update("viewForm:viewTable:planBar");
        } catch (Exception e) {
            editor.error(e.getMessage());
        }
    }

    /** The user's edit sessions on the cubes of this view's database (the view's cube, and planning cubes forecasts went into). */
    public List<PlanService.Session> getPlanSessions() {
        ICube cube = editor.getViewDetail().getSelectedCube();
        if (cube == null || !Boolean.TRUE.equals(planningAvailable)) {
            return List.of();
        }
        return planService().sessions(sessionId()).stream().filter(x -> x.database().equals(cube.getDatabase().getName())).toList();
    }

    public void commitPlanSession(String cubeName, String variant) {
        try {
            ICube cube = editor.getViewDetail().getSelectedCube();
            planService().commit(sessionId(), cube.getDatabase().getName(), cubeName, variant);
            editor.info("Plan " + variant + " of " + cubeName + " saved.");
        } catch (Exception e) {
            editor.error(e.getMessage());
        }
    }

    public void undoPlanSession(String cubeName, String variant) {
        try {
            ICube cube = editor.getViewDetail().getSelectedCube();
            planService().undo(sessionId(), cube.getDatabase().getName(), cubeName, variant);
            editor.refresh();
            editor.info("Changes of " + variant + " of " + cubeName + " undone.");
        } catch (Exception e) {
            editor.error(e.getMessage());
        }
    }

    // taking forecasts over into a planning cube (resource/doc-internal/plans/olap-forecast.md §8.2)

    /** A forecast cell of the view, and where it goes in the chosen planning cube and variant. */
    public static class TakeoverItem {
        private final String source;
        private final double value;
        private final java.util.Map<String, IElement> elements;
        private IElement[] target;
        private String targetLabel;
        private Double current;
        private String refusal;

        TakeoverItem(String source, double value, java.util.Map<String, IElement> elements) {
            this.source = source;
            this.value = value;
            this.elements = elements;
        }

        public String getSource() {
            return source;
        }

        public double getValue() {
            return value;
        }

        public String getTargetLabel() {
            return targetLabel;
        }

        public Double getCurrent() {
            return current;
        }

        public String getRefusal() {
            return refusal;
        }
    }

    private List<TakeoverItem> takeoverItems = new ArrayList<>();
    private List<String> takeoverCubes;
    private String takeoverCube;
    private String takeoverVariant;

    /** The forecast of a view cell (markup {@code prognosis}), or null. */
    private TakeoverItem forecastCell(OlapDataRow row, int colIndex) {
        ICellMarkup markup = row.getMarkup(colIndex);
        Double value = row.getRawValue(colIndex - row.getRawDataOffset());
        if (!isForecast(markup) || value == null) {
            return null;
        }
        ICube cube = editor.getViewDetail().getSelectedCube();
        java.util.Map<String, IElement> elements = new java.util.HashMap<>();
        for (java.util.Map.Entry<String, IElement> e : viewElements(row, colIndex).entrySet()) {
            IDimension dim = cube.getDimensionByName(e.getKey());
            elements.put(e.getKey(), dim != null ? cubeElement(dim, e.getValue()) : null);
        }
        // as the table shows the cell: the texts of its row's and column's headers
        List<String> names = new ArrayList<>();
        for (int i = 0; i < editor.getViewDetail().getRows().size(); i++) {
            names.add(headerText(row, row.translateDimensionCoordinate(i)));
        }
        for (int i = 0; i < editor.getViewDetail().getColumns().size(); i++) {
            names.add(headerText(editor.getViewDetail().getOlapData().get(i), colIndex));
        }
        return new TakeoverItem(String.join(" / ", names), value, elements);
    }

    private static String headerText(OlapDataRow row, int index) {
        Object[] data = row.getData();
        if (data != null && index >= 0 && index < data.length && data[index] != null && !data[index].toString().isBlank()) {
            return data[index].toString();
        }
        IElement e = row.getElement(index);
        return e != null ? e.getName() : "?";
    }

    /** The forecast cells the view shows now. */
    public List<TakeoverItem> getForecastCells() {
        List<TakeoverItem> result = new ArrayList<>();
        List<OlapDataRow> data = editor.getViewDetail().getOlapData();
        if (data == null || editor.getViewDetail().getSelectedCube() == null) {
            return result;
        }
        for (OlapDataRow row : data) {
            if (row.isSum() || row.getData() == null) {
                continue;
            }
            for (int i = 0; i < row.getData().length; i++) {
                TakeoverItem item = forecastCell(row, i);
                if (item != null) {
                    result.add(item);
                }
            }
        }
        return result;
    }

    /** The plan bar's "take over": every forecast the view shows. */
    public void takeOverForecasts() {
        List<TakeoverItem> items = getForecastCells();
        if (items.isEmpty()) {
            editor.info("The View shows no forecast.");
            return;
        }
        prepareTakeover(items);
    }

    private void prepareTakeover(List<TakeoverItem> items) {
        takeoverItems = new ArrayList<>(items);
        List<String> cubes = getTakeoverCubes();
        if (takeoverCube == null || !cubes.contains(takeoverCube)) {
            takeoverCube = cubes.isEmpty() ? null : cubes.get(0);
            takeoverVariant = null;
        }
        List<String> variants = getTakeoverVariants();
        if (takeoverVariant == null || !variants.contains(takeoverVariant)) {
            takeoverVariant = variants.isEmpty() ? null : variants.get(0);
        }
        resolveTakeover();
        PrimeFaces.current().ajax().update("takeoverDialog");
        PrimeFaces.current().executeScript("PF('takeoverDialog').show()");
    }

    private ICube takeoverTarget() {
        ICube cube = editor.getViewDetail().getSelectedCube();
        return cube != null && takeoverCube != null ? cube.getDatabase().getCubeByName(takeoverCube) : null;
    }

    /** The planning cubes of the view's database. */
    public List<String> getTakeoverCubes() {
        if (takeoverCubes == null) {
            ICube cube = editor.getViewDetail().getSelectedCube();
            takeoverCubes = cube == null ? List.of()
                    : PlanService.planningCubes(cube.getDatabase()).stream().map(ICube::getName).toList();
        }
        return takeoverCubes;
    }

    /** The open variants of the chosen planning cube. */
    public List<String> getTakeoverVariants() {
        ICube target = takeoverTarget();
        List<String> result = new ArrayList<>();
        int plan = target != null ? PlanService.planDimension(target) : -1;
        if (plan >= 0) {
            PlanDimension roles = PlanService.planRoles(target, plan);
            for (IElement e : target.getDimensions()[plan].getElements()) {
                if (roles.isOpen(e)) {
                    result.add(e.getName());
                }
            }
        }
        return result;
    }

    /** Another planning cube chosen: its first open variant. */
    public void onTakeoverCubeChanged() {
        List<String> variants = getTakeoverVariants();
        takeoverVariant = variants.isEmpty() ? null : variants.get(0);
        resolveTakeover();
    }

    /** Finds each forecast's cell in the chosen planning cube and variant, its value there, or why it can't be written. */
    public void resolveTakeover() {
        ICube target = takeoverTarget();
        int plan = target != null ? PlanService.planDimension(target) : -1;
        IElement variant = plan >= 0 && takeoverVariant != null ? target.getDimensions()[plan].getElementByName(takeoverVariant) : null;
        for (TakeoverItem item : takeoverItems) {
            item.target = null;
            item.targetLabel = null;
            item.current = null;
            item.refusal = null;
            if (variant == null) {
                item.refusal = "Choose a planning cube with an open plan variant";
                continue;
            }
            try {
                item.target = PlanService.targetPath(target, item.elements, variant);
                item.targetLabel = java.util.Arrays.stream(item.target).map(IElement::getName).collect(java.util.stream.Collectors.joining(" / "));
                item.refusal = PlanService.refusal(target, item.target, editor.mayPlan());
                if (item.refusal == null) {
                    item.refusal = accessRefusal(target, item.target);
                }
                if (item.refusal == null) {
                    item.refusal = planService().editedByOther(sessionId(), target, item.target);
                }
                Object v = target.getCell(item.target).getValue();
                item.current = v instanceof Number n ? n.doubleValue() : null;
            } catch (PlanService.PlanRefusedException e) {
                item.refusal = e.getMessage();
            } catch (Exception e) {
                item.current = null;
            }
        }
    }

    /** Writes the forecasts into the chosen variant (proportionally onto a consolidated cell), in the user's edit session. */
    public void applyTakeover() {
        ICube target = takeoverTarget();
        int written = 0;
        for (TakeoverItem item : takeoverItems) {
            if (item.target == null || item.refusal != null) {
                continue;
            }
            try {
                planService().write(sessionId(), userName(), editor.mayPlan(), target, item.target, item.value, ICube.PlanWriteMode.PROPORTIONAL, "forecast");
                written++;
            } catch (Exception e) {
                editor.error(item.source + ": " + e.getMessage());
            }
        }
        PrimeFaces.current().executeScript("PF('takeoverDialog').hide()");
        PrimeFaces.current().ajax().update("viewForm:viewTable:planBar");
        if (written > 0) {
            editor.info(written + " forecast(s) taken over into " + takeoverVariant + " of " + takeoverCube + ": save or undo them in the planning bar.");
        }
    }

    public List<TakeoverItem> getTakeoverItems() {
        return takeoverItems;
    }

    public boolean isTakeoverPossible() {
        return takeoverItems.stream().anyMatch(i -> i.target != null && i.refusal == null);
    }

    public String getTakeoverCube() {
        return takeoverCube;
    }

    public void setTakeoverCube(String takeoverCube) {
        this.takeoverCube = takeoverCube;
    }

    public String getTakeoverVariant() {
        return takeoverVariant;
    }

    public void setTakeoverVariant(String takeoverVariant) {
        this.takeoverVariant = takeoverVariant;
    }

    /** The plan dimension's elements a version can be copied from (the actual element and the variants). */
    public List<String> getPlanCopySources() {
        return planElements(false);
    }

    /** The open variants a version can be copied onto. */
    public List<String> getPlanCopyTargets() {
        return planElements(true);
    }

    private List<String> planElements(boolean openVariantsOnly) {
        ICube cube = editor.getViewDetail().getSelectedCube();
        int plan = cube != null ? PlanService.planDimension(cube) : -1;
        List<String> result = new ArrayList<>();
        if (plan >= 0) {
            PlanDimension roles = PlanService.planRoles(cube, plan);
            for (IElement e : cube.getDimensions()[plan].getElements()) {
                boolean take = openVariantsOnly ? roles.isOpen(e) : roles.isActual(e) || roles.isVariant(e);
                if (take) {
                    result.add(e.getName());
                }
            }
        }
        return result;
    }

    /** Copies a version: {@code copyFrom}'s cells onto the open variant {@code copyTo}, changed as the copy dialog's number says. */
    public void copyPlanVersion() {
        try {
            ICube cube = editor.getViewDetail().getSelectedCube();
            String restricted = planAccess().copyRefusal(editor.planUser(), editor.planConnection(), cube);
            if (restricted != null) {
                throw new PlanService.PlanRefusedException(restricted);
            }
            IDimension dim = cube.getDimensions()[PlanService.planDimension(cube)];
            ValueKind kind = kind(copyKind);
            double input = copyValue != null ? copyValue : 0.0;
            IDimension period = copyPeriodDimension != null && !copyPeriodDimension.isBlank() ? cube.getDimensionByName(copyPeriodDimension) : null;
            int measures = PlanService.measureDimension(cube);
            IElement measure = kind != ValueKind.CHANGE_PERCENT && measures >= 0 && copyMeasure != null
                    ? cube.getDimensions()[measures].getElementByName(copyMeasure)
                    : null;
            PlanService.CellsWritten w = planService().copy(userName(), editor.mayPlan(), cube, dim.getElementByName(copyFrom), dim.getElementByName(copyTo), kind, input,
                    period, period != null ? period.getElementByName(copyPeriodFrom) : null, period != null ? period.getElementByName(copyPeriodTo) : null, measure);
            editor.refresh();
            PrimeFaces.current().executeScript("PF('planCopyDialog').hide()");
            String change = kind == ValueKind.CHANGE_PERCENT && input == 0 ? "" : ", " + kind.describe(input);
            editor.info(copyTo + (period != null ? " " + copyPeriodTo : "") + (measure != null ? " / " + copyMeasure : "") + " is now " + copyFrom
                    + (period != null ? " " + copyPeriodFrom : "") + change + " (" + w.written() + " cells"
                    + (w.cleared() > 0 ? ", " + w.cleared() + " other cells cleared" : "")
                    + (w.unmapped() > 0 ? "; " + w.unmapped() + " cells without a counterpart in " + copyPeriodTo + " left out" : "") + ").");
        } catch (Exception e) {
            editor.error(e.getMessage());
        }
    }

    private static ValueKind kind(String name) {
        try {
            return ValueKind.valueOf(name);
        } catch (Exception e) {
            return ValueKind.SET_TO;
        }
    }

    /** The kinds of number of the cell and copy dialogs, as names (labels: {@link #valueKindLabel}). */
    public List<String> getValueKinds() {
        return java.util.Arrays.stream(ValueKind.values()).map(Enum::name).toList();
    }

    public String valueKindLabel(String kind) {
        return kind(kind).getLabel();
    }

    /** The spread mode changed: with "set to", the number starts again from the new base (the reference's value, or the current one). */
    public void onPlanModeChanged() {
        if (kind(planKind) == ValueKind.SET_TO) {
            planValue = planBase();
        }
    }

    /** The cell dialog's number changed its meaning: "set to" starts from the base (the current value, or the reference's), a change from 0. */
    public void onPlanKindChanged() {
        planValue = kind(planKind) == ValueKind.SET_TO ? planBase() : Double.valueOf(0.0);
    }

    /** The copy dialog's number changed its meaning: starts from 0 (a change) or empty (a total); the measure from the layout. */
    public void onCopyKindChanged() {
        copyValue = kind(copyKind) == ValueKind.SET_TO ? null : Double.valueOf(0.0);
        if (copyMeasure == null) {
            copyMeasure = defaultMeasure();
        }
    }

    /** The base of the cell dialog's number: the reference's value with "like a reference", else the cell's current value. */
    private Double planBase() {
        if (isPlanLike()) {
            Double ref = referenceValue();
            return ref != null ? ref : 0.0;
        }
        return planCurrent != null ? planCurrent : 0.0;
    }

    private Double referenceValue() {
        try {
            return numericValue(referenceCell());
        } catch (Exception e) {
            return null;
        }
    }

    /** The reference cell of "like a reference" for the dialog's cell, version and period. */
    private IElement[] referenceCell() {
        ICube cube = editor.getViewDetail().getSelectedCube();
        IElement reference = cube.getDimensions()[PlanService.planDimension(cube)].getElementByName(planReference);
        return PlanService.referencePath(cube, planPath, reference, planFrom, planTo);
    }

    private Double numericValue(IElement[] path) {
        Object v = editor.getViewDetail().getSelectedCube().getCell(path).getValue();
        return v instanceof Number n ? n.doubleValue() : null;
    }

    /** What the cell will show after the write (the new total), for the dialog. */
    public String getPlanResult() {
        if (planPath == null || planValue == null) {
            return "";
        }
        return new java.text.DecimalFormat("#,##0.##").format(kind(planKind).target(planBase(), planValue));
    }

    /** The measures of the cube ("change by" and "set to" in the copy dialog copy one of them), empty without a measure dimension. */
    public List<String> getPlanMeasures() {
        List<String> result = new ArrayList<>();
        ICube cube = editor.getViewDetail().getSelectedCube();
        int measures = cube != null ? PlanService.measureDimension(cube) : -1;
        if (measures >= 0) {
            for (IElement e : cube.getDimensions()[measures].getElements()) {
                result.add(e.getName());
            }
        }
        return result;
    }

    /** The View's measure: the filter element of the measure dimension, or its first selected element. */
    private String defaultMeasure() {
        ICube cube = editor.getViewDetail().getSelectedCube();
        int measures = cube != null ? PlanService.measureDimension(cube) : -1;
        if (measures < 0) {
            return null;
        }
        String name = cube.getDimensions()[measures].getName();
        List<DynamicDimension> dims = new ArrayList<>();
        dims.addAll(editor.getViewDetail().getFilters());
        dims.addAll(editor.getViewDetail().getRows());
        dims.addAll(editor.getViewDetail().getColumns());
        for (DynamicDimension d : dims) {
            if (!d.getName().equals(name)) {
                continue;
            }
            List<ElementWrapper> candidates = new ArrayList<>();
            if (d.getSelectedFilterElement() != null) {
                candidates.add(d.getSelectedFilterElement());
            }
            candidates.addAll(d.getSelectedElementObjects());
            for (ElementWrapper w : candidates) {
                if (!w.isArteficial() && w.getElement() != null) {
                    return w.getElement().getName();
                }
            }
        }
        List<String> all = getPlanMeasures();
        return all.isEmpty() ? null : all.get(0);
    }

    /** Whether the cube has a time dimension: only then do the dialogs offer a period. */
    public boolean isPlanHasPeriods() {
        return !getPlanPeriodDimensions().isEmpty();
    }

    public boolean isCopyNeedsMeasure() {
        return kind(copyKind) != ValueKind.CHANGE_PERCENT && !getPlanMeasures().isEmpty();
    }

    public String getPlanKind() {
        return planKind;
    }

    public void setPlanKind(String planKind) {
        this.planKind = planKind;
    }

    public String getCopyKind() {
        return copyKind;
    }

    public void setCopyKind(String copyKind) {
        this.copyKind = copyKind;
    }

    public String getCopyMeasure() {
        return copyMeasure;
    }

    public void setCopyMeasure(String copyMeasure) {
        this.copyMeasure = copyMeasure;
    }

    /**
     * Opens the copy dialog: from the actual element (unless a source was chosen before) onto an open variant, the period
     * from the View's layout ({@link #defaultCopyPeriod}).
     */
    public void prepareCopy() {
        List<String> sources = getPlanCopySources();
        if (copyFrom == null || !sources.contains(copyFrom)) {
            ICube cube = editor.getViewDetail().getSelectedCube();
            int plan = cube != null ? PlanService.planDimension(cube) : -1;
            copyFrom = plan >= 0 ? PlanService.planRoles(cube, plan).getActualName() : null;
        }
        List<String> targets = getPlanCopyTargets();
        if (copyTo == null || !targets.contains(copyTo)) {
            copyTo = targets.stream().filter(t -> !t.equals(copyFrom)).findFirst().orElse(null);
        }
        defaultCopyPeriod();
        copyMeasure = defaultMeasure();
        PrimeFaces.current().ajax().update("planCopyDialog");
        PrimeFaces.current().executeScript("PF('planCopyDialog').show()");
    }

    /**
     * The period of "copy a version" from the layout: the first time dimension of the View (rows, columns, filters) whose
     * selected elements name years; onto the latest of them (the year planned), from the latest year before it in which the
     * source version has values ({@link #copySourceYear}). None: the whole version.
     */
    private void defaultCopyPeriod() {
        copyPeriodDimension = null;
        copyPeriodFrom = null;
        copyPeriodTo = null;
        ICube cube = editor.getViewDetail().getSelectedCube();
        if (cube == null) {
            return;
        }
        List<DynamicDimension> dims = new ArrayList<>();
        dims.addAll(editor.getViewDetail().getRows());
        dims.addAll(editor.getViewDetail().getColumns());
        dims.addAll(editor.getViewDetail().getFilters());
        for (DynamicDimension d : dims) {
            IDimension cubeDim = cube.getDimensionByName(d.getName());
            if (cubeDim == null || !getPlanPeriodDimensions().contains(d.getName())) {
                continue;
            }
            java.util.TreeMap<Integer, String> years = new java.util.TreeMap<>();
            List<ElementWrapper> selected = new ArrayList<>(d.getSelectedElementObjects());
            if (d.getSelectedFilterElement() != null) {
                selected.add(d.getSelectedFilterElement());
            }
            for (ElementWrapper w : selected) {
                IElement e = w.isArteficial() ? null : w.getElement();
                String year = e != null ? PlanService.yearIn(e.getName()) : null;
                if (year != null && cubeDim.getElementByName(e.getName()) != null) {
                    years.putIfAbsent(Integer.parseInt(year), e.getName());
                }
            }
            if (!years.isEmpty()) {
                String from = copySourceYear(cube, cubeDim, years.lastKey(), years.lastEntry().getValue());
                if (from != null) {
                    copyPeriodDimension = d.getName();
                    copyPeriodFrom = from;
                    copyPeriodTo = years.lastEntry().getValue();
                    return;
                }
            }
        }
    }

    /** How far back {@link #copySourceYear} looks for a year with values. */
    private static final int COPY_YEARS_BACK = 30;

    /**
     * The period to copy from onto {@code to} (a period of {@code year}, e.g. "2027" or "Jan 2027"): the same period of the
     * latest earlier year in which the source version has values, else the year before; null when the dimension has neither.
     */
    private String copySourceYear(ICube cube, IDimension dim, int year, String to) {
        int plan = PlanService.planDimension(cube);
        IElement source = plan >= 0 && copyFrom != null ? cube.getDimensions()[plan].getElementByName(copyFrom) : null;
        String fallback = null;
        for (int y = year - 1; y >= year - COPY_YEARS_BACK; y--) {
            IElement candidate = dim.getElementByName(to.replace(String.valueOf(year), String.valueOf(y)));
            if (candidate == null) {
                continue;
            }
            if (fallback == null) {
                fallback = candidate.getName();
            }
            if (source == null || PlanService.hasValues(cube, source, dim, candidate)) {
                return candidate.getName();
            }
        }
        return fallback;
    }

    /**
     * A period dimension chosen by hand: periods that aren't its elements are replaced by its latest year and the latest year
     * before it in which the source version has values, so the usual case "last year onto the planned year" needs no further
     * choice.
     */
    public void onCopyPeriodDimensionChanged() {
        List<String> elements = getPlanPeriodElements();
        if (copyPeriodFrom != null && copyPeriodTo != null && elements.contains(copyPeriodFrom) && elements.contains(copyPeriodTo)) {
            return;
        }
        java.util.TreeMap<Integer, String> years = new java.util.TreeMap<>();
        for (String e : elements) {
            if (e.equals(PlanService.yearIn(e))) { // the years themselves, not their months or days
                years.put(Integer.parseInt(e), e);
            }
        }
        ICube cube = editor.getViewDetail().getSelectedCube();
        String from = years.isEmpty() || cube == null ? null
                : copySourceYear(cube, cube.getDimensionByName(copyPeriodDimension), years.lastKey(), years.lastEntry().getValue());
        if (from != null) {
            copyPeriodTo = years.lastEntry().getValue();
            copyPeriodFrom = from;
        } else {
            copyPeriodFrom = elements.isEmpty() ? null : elements.get(0);
            copyPeriodTo = copyPeriodFrom;
        }
    }

    /** The time dimensions of the View's cube (a period of "copy a version" lies in one of them). */
    public List<String> getPlanPeriodDimensions() {
        ICube cube = editor.getViewDetail().getSelectedCube();
        return cube != null ? PlanService.timeDimensionNames(cube) : List.of();
    }

    /** The periods of the chosen dimension: its elements, or in a large one (days) only its consolidated ones (years, months). */
    public List<String> getPlanPeriodElements() {
        List<String> result = new ArrayList<>();
        ICube cube = editor.getViewDetail().getSelectedCube();
        IDimension d = cube != null && copyPeriodDimension != null ? cube.getDimensionByName(copyPeriodDimension) : null;
        if (d == null) {
            return result;
        }
        IElement[] elements = d.getElements();
        boolean large = elements.length > 400;
        for (IElement e : elements) {
            if (!large || e.getChildCount() > 0) {
                result.add(e.getName());
            }
        }
        return result;
    }

    public String getCopyPeriodDimension() {
        return copyPeriodDimension;
    }

    public void setCopyPeriodDimension(String copyPeriodDimension) {
        this.copyPeriodDimension = copyPeriodDimension;
    }

    public String getCopyPeriodFrom() {
        return copyPeriodFrom;
    }

    public void setCopyPeriodFrom(String copyPeriodFrom) {
        this.copyPeriodFrom = copyPeriodFrom;
    }

    public String getCopyPeriodTo() {
        return copyPeriodTo;
    }

    public void setCopyPeriodTo(String copyPeriodTo) {
        this.copyPeriodTo = copyPeriodTo;
    }

    /** A forecast cell of a Time Comparison element in mode PROGNOSIS (markup prognosis). */
    private static boolean isForecast(ICellMarkup markup) {
        return markup != null && "prognosis".equals(markup.getMarkup());
    }

    /** Whether the View shows a forecast now (a cell with markup prognosis): only then the bar offers to take forecasts over. */
    public boolean getForecastsAvailable() {
        List<OlapDataRow> data = editor.getViewDetail().getOlapData();
        if (data == null) {
            return false;
        }
        for (OlapDataRow row : data) {
            if (row.isSum() || row.getData() == null) {
                continue;
            }
            for (int i = 0; i < row.getData().length; i++) {
                if (isForecast(row.getMarkup(i))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** How a total is spread (Spread); a base cell has no spread. */
    public List<String> getPlanModes(boolean consolidated) {
        return consolidated ? java.util.Arrays.stream(Spread.values()).map(Enum::name).toList() : List.of(Spread.PROPORTIONAL.name());
    }

    public String planModeLabel(String mode) {
        return Spread.of(mode).label;
    }

    /**
     * Defaults of "like a reference": the actual element; when a time element of the cell names a year (2026, 03.2026), the
     * year before as the period to plan like.
     */
    private void preparePlanReference(ICube cube, IElement[] path) {
        PlanDimension roles = PlanService.planRoles(cube, PlanService.planDimension(cube));
        planReference = roles.getActual() != null ? roles.getActual().getName() : null;
        planFrom = null;
        planTo = null;
        List<String> time = PlanService.timeDimensionNames(cube);
        IDimension[] dims = cube.getDimensions();
        for (int d = 0; d < dims.length && planTo == null; d++) {
            String year = time.contains(dims[d].getName()) ? PlanService.yearIn(path[d].getName()) : null;
            if (year != null) {
                planTo = year;
                planFrom = String.valueOf(Integer.parseInt(year) - 1);
            }
        }
    }

    /** The reference cell of "like a reference" and its value, or why there is none. */
    public String getPlanReferenceLabel() {
        if (planPath == null || planReference == null) {
            return "";
        }
        try {
            IElement[] ref = referenceCell();
            Double v = numericValue(ref);
            return java.util.Arrays.stream(ref).map(IElement::getName).collect(java.util.stream.Collectors.joining(" / ")) + ": "
                    + (v != null ? new java.text.DecimalFormat("#,##0.##").format(v) : "empty");
        } catch (Exception e) {
            return e.getMessage();
        }
    }

    public String getPlanReference() {
        return planReference;
    }

    public void setPlanReference(String planReference) {
        this.planReference = planReference;
    }

    public String getPlanFrom() {
        return planFrom;
    }

    public void setPlanFrom(String planFrom) {
        this.planFrom = planFrom;
    }

    public String getPlanTo() {
        return planTo;
    }

    public void setPlanTo(String planTo) {
        this.planTo = planTo;
    }

    public boolean isPlanLike() {
        return Spread.of(planMode) == Spread.LIKE_REFERENCE;
    }

    public String getPlanCellLabel() {
        return planCellLabel;
    }

    public Double getPlanCurrent() {
        return planCurrent;
    }

    public Double getPlanValue() {
        return planValue;
    }

    public void setPlanValue(Double planValue) {
        this.planValue = planValue;
    }

    public String getPlanMode() {
        return planMode;
    }

    public void setPlanMode(String planMode) {
        this.planMode = planMode;
    }

    public boolean isPlanConsolidated() {
        return planConsolidated;
    }

    public String getPlanRefusal() {
        return planRefusal;
    }

    public List<PlanWrite> getPlanHistory() {
        return planHistory;
    }

    public String getCopyFrom() {
        return copyFrom;
    }

    public void setCopyFrom(String copyFrom) {
        this.copyFrom = copyFrom;
    }

    public String getCopyTo() {
        return copyTo;
    }

    public void setCopyTo(String copyTo) {
        this.copyTo = copyTo;
    }

    public Double getCopyValue() {
        return copyValue;
    }

    public void setCopyValue(Double copyValue) {
        this.copyValue = copyValue;
    }
}
