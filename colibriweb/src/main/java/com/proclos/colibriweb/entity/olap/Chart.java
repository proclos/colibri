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

package com.proclos.colibriweb.entity.olap;

import java.text.DateFormat;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.MessageFormat;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.proclos.colibriweb.editors.olap.LayoutDetail;
import com.proclos.colibriweb.olap.DynamicDimension;
import com.proclos.colibriweb.olap.ElementInfo;
import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.olap.OlapDataRow;
import com.proclos.colibriweb.system.PageThemes;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.joc.IElement;

public class Chart {
	private static final ObjectMapper CHART_MAPPER = new ObjectMapper();
	private static final double NEGATIVE_EPSILON = 1.0e-9;
	private static final String[] DEFAULT_PALETTE = new String[] { "#1f77b4", "#ff7f0e", "#2ca02c", "#d62728", "#9467bd", "#8c564b", "#e377c2", "#7f7f7f",
			"#bcbd22", "#17becf", "#003f5c", "#ffa600", "#7a5195", "#ef5675", "#2f4b7c", "#f95d6a", "#06d6a0", "#ffd166", "#118ab2", "#8338ec" };

	/** Series colours: the portal customer theme's palette on its portal pages, otherwise {@link #DEFAULT_PALETTE}. */
	private String[] palette;

	private String[] palette() {
		if (palette == null) {
			String[] themed = PageThemes.currentChartPalette();
			palette = themed != null && themed.length > 0 ? themed : DEFAULT_PALETTE;
		}
		return palette;
	}
	private static final DateTimeFormatter[] DATE_TIME_LABEL_FORMATTERS = new DateTimeFormatter[] { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
			DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"), DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"),
			DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"), DateTimeFormatter.ofPattern("MM/dd/yyyy HH:mm:ss"),
			DateTimeFormatter.ofPattern("MM/dd/yyyy HH:mm") };
	private static final DateTimeFormatter[] DATE_LABEL_FORMATTERS = new DateTimeFormatter[] { DateTimeFormatter.ISO_LOCAL_DATE,
			DateTimeFormatter.ofPattern("yyyy-MM-dd"), DateTimeFormatter.ofPattern("yyyy/MM/dd"), DateTimeFormatter.ofPattern("dd.MM.yyyy"),
			DateTimeFormatter.ofPattern("MM/dd/yyyy") };

	private static class XAxisValues {
		final List<Double> values;
		final List<String> labels;
		final boolean categoryLike;

		XAxisValues(List<Double> values, List<String> labels, boolean categoryLike) {
			this.values = values;
			this.labels = labels;
			this.categoryLike = categoryLike;
		}
	}

	private static class CompressionResult {
		final List<String> labels;
		final List<Double> values;

		CompressionResult(List<String> labels, List<Double> values) {
			this.labels = labels;
			this.values = values;
		}
	}

	/**
	 * 
	 */

	private ChartViewSetting setting;

	private ChartType chartTypeX = null;

	private String primeChartConfig;
	private List<String> primeChartConfigs;
	private List<KpiCards.Card> kpiCards;
	private List<EventRow> eventRows;
	private List<RankingRow> rankingRows;
	private List<OlapDataRow> allRows;
	/** The lists {@link #allRows} was built from: when the widget's data changes, they do. */
	private List<OlapDataRow> allRowsData;
	private List<OlapDataRow> allRowsCut;
	private LayoutDetail<?> dataDetail;

	public static enum ChartType {
		TABLE, // -1
		BARS, // 0
		BARS_ACC, // 1
		LINES, // 2
		LINES_ACC, // 3
		XY_LINES, // 4
		XY_LINES_ACC, // 5
		PIE, // 6
		RING, // 7
		POLAR_AREA, // 8
		KPI, // 9: cards, not a Chart.js chart (see KpiCards)
		EVENT_LIST, // 10: a list of rows with a progress bar (see getEventRows)
		RANKING; // 11: a numbered list of rows, each with a bar and its value (see getRankingRows)

		// --- Label for friendlyName --------------------------------
		public String getLabel() {
			switch (this) {
				case TABLE:
					return "table";
				case BARS:
					return "bars";
				case BARS_ACC:
					return "bars acc";
				case LINES:
					return "lines";
				case LINES_ACC:
					return "lines acc";
				case XY_LINES:
					return "xy-lines";
				case XY_LINES_ACC:
					return "xy-lines acc";
				case PIE:
					return "pie";
				case RING:
					return "ring";
				case POLAR_AREA:
					return "polar area";
				case KPI:
					return "kpi";
				case EVENT_LIST:
					return "event list";
				case RANKING:
					return "ranking";
			}
			return null;
		}

		public String getIcon() {
			switch (this) {
				case TABLE:
					return "table_chart";
				case BARS_ACC:
				case BARS:
					return "bar_chart";
				case LINES:
				case LINES_ACC:
				case XY_LINES:
				case XY_LINES_ACC:
					return "stacked_line_chart";
				case PIE:
					return "pie_chart";
				case RING:
					return "donut_large";
				case POLAR_AREA:
					return "donut_small";
				case KPI:
					return "speed";
				case EVENT_LIST:
					return "list_alt";
				case RANKING:
					return "leaderboard";
			}
			return null;
		}

		public Integer getIndex() {
			return this.ordinal() - 1;
		}

		/**
		 * Whether the dashboard designer offers the type for a new choice. EVENT_LIST is not offered (2026-11-26: not
		 * used, still work to do before it is); a widget that has it keeps it and still renders.
		 */
		public boolean isSelectable() {
			return this != EVENT_LIST;
		}

		/** The type of a stored index; null for an unknown one. */
		public static ChartType ofIndex(Integer index) {
			if (index == null || index + 1 < 0 || index + 1 >= values().length) {
				return null;
			}
			return values()[index + 1];
		}
	}

	public Chart() {
		setSetting(new ChartViewSetting());
	}

	public Chart(ChartViewSetting setting, LayoutDetail<?> dataDetail) {
		this.setting = setting;
		this.dataDetail = dataDetail;
	}

	public ChartViewSetting getSetting() {
		return setting;
	}

	public void setSetting(ChartViewSetting setting) {
		this.setting = setting;
	}

	public LayoutDetail<?> getDataDetail() {
		return dataDetail;
	}

	public void setDataDetail(LayoutDetail<?> dataDetail) {
		this.dataDetail = dataDetail;
	}

	public ChartType getChartTypeX() {
		if (chartTypeX == null) {
			chartTypeX = getSetting() == null ? ChartType.values()[0] : ChartType.values()[getSetting().getChartType() + 1];
		}
		return chartTypeX;
	}

	public void setChartTypeX(ChartType chartTypeX) {
		this.chartTypeX = chartTypeX;
	}

	public Integer getChartType() {
		return getSetting().getChartType();
	}

	public void setChartType(Integer chartType) {
		if (typeGroup(getSetting().getChartType()) != typeGroup(chartType)) {
			// the column count means something else per group: "select column n" for charts, the progress
			// column for the event list, value/comparison pairs for KPI, nothing for a table -- never carry it over
			getSetting().setColumnCount(0);
		}
		getSetting().setChartType(chartType);
		primeChartConfig = null;
		primeChartConfigs = null;
		kpiCards = null;
		eventRows = null;
		rankingRows = null;
	}

	public void onChartTypeChanged() {
	}

	public String getPrimeChartConfig() {
		if (primeChartConfig == null) {
			primeChartConfig = buildPrimeChartConfig();
		}
		return primeChartConfig;
	}

	public List<String> getPrimeChartConfigs() {
		if (primeChartConfigs == null) {
			primeChartConfigs = buildPrimeChartConfigs();
		}
		return primeChartConfigs;
	}

	public boolean isCircularMultiChart() {
		return isCircularChartType(getChartType()) && getPrimeChartConfigs().size() > 1;
	}

	public Integer getCircularChartColumns() {
		if (getSetting() == null) {
			return 2;
		}
		return getSetting().getCircularColumns();
	}

	private int getConfiguredChartWidth() {
		if (getSetting() == null || getSetting().getWidth() == null) {
			return 600;
		}
		return Math.max(200, getSetting().getWidth());
	}

	private int getConfiguredChartHeight() {
		if (getSetting() == null || getSetting().getEffectiveHeight() == null) {
			return 300;
		}
		return Math.max(160, getSetting().getEffectiveHeight());
	}

	private int getCircularMultiChartColumnCount() {
		boolean vertical = Boolean.TRUE.equals(getSetting() != null ? getSetting().getSwapAxes() : Boolean.FALSE);
		if (vertical) {
			return 1;
		}
		int chartCount = Math.max(1, getPrimeChartConfigs().size());
		return Math.min(Math.max(1, getCircularChartColumns()), chartCount);
	}

	public String getCircularMultiContainerStyle() {
		int columns = getCircularMultiChartColumnCount();
		int minItemWidth = Math.max(180, getConfiguredChartWidth() / Math.max(1, columns));
		return "display:grid;grid-template-columns:repeat(" + columns + ", minmax(" + minItemWidth + "px, 1fr));gap:12px;align-items:stretch;overflow-x:auto;";
	}

	public String getCircularMultiItemStyle() {
		return "min-width:0;";
	}

	public String getCircularMultiChartStyle() {
		int chartCount = Math.max(1, getPrimeChartConfigs().size());
		int columns = getCircularMultiChartColumnCount();
		int rows = (int) Math.ceil((double) chartCount / Math.max(1, columns));
		int scaledHeight = Math.max(140, getConfiguredChartHeight() / Math.max(1, rows));
		return "height:" + scaledHeight + "px;width:100%;";
	}

	public void setPrimeChartConfig(String primeChartConfig) {
		this.primeChartConfig = primeChartConfig;
		this.primeChartConfigs = null;
		this.kpiCards = null; // new data: rebuilt on the next render, like the Chart.js config
		this.eventRows = null;
		this.rankingRows = null;
	}

	/**
	 * Groups by what the column count means: 0 = the progress column (event list), 1 = "select column n"
	 * (Chart.js charts), 2 = value/comparison pairs (KPI), 3 = nothing (table).
	 */
	private static int typeGroup(Integer chartType) {
		if (chartType == null || chartType < 0) {
			return 3;
		}
		if (ChartType.EVENT_LIST.getIndex().equals(chartType)) {
			return 0;
		}
		return ChartType.KPI.getIndex().equals(chartType) ? 2 : 1;
	}

	/** A Chart.js chart, rendered with p:chart alone (not the table, KPI cards, the event list or the ranking). */
	public boolean isChartJs() {
		return getChartType() != null && getChartType() >= 0 && typeGroup(getChartType()) == 1 && !isRanking();
	}

	/**
	 * A {@link ChartType#RANKING} widget: the rows as a numbered list, each line with its rank, name, attribute
	 * columns, a bar for one value column and that value as the View formats it ({@link #getRankingRows()}). The
	 * View's sort and the row count make it a "top n". The value column is the setting's column count as for a
	 * Chart.js chart ("select column n"), the first one with 0. HTML only (since 2026-11-26): before, the bars were a
	 * Chart.js chart beside the list, kept aligned with it by a script.
	 */
	public boolean isRanking() {
		return ChartType.RANKING.getIndex().equals(getChartType());
	}

	/**
	 * One line of a {@link ChartType#RANKING}: {@code value} the raw cell (null when empty), {@code valueText} the cell as
	 * the View formats it, {@code share} the bar's length in percent of the largest value (0 for empty and negative ones).
	 */
	public record RankingRow(String name, String meta, Double value, String valueText, double share) {
	}

	/** The lines of a {@link ChartType#RANKING} widget, in the View's order; see {@link #isRanking()}. */
	public List<RankingRow> getRankingRows() {
		if (rankingRows == null) {
			rankingRows = buildRankingRows();
		}
		return rankingRows;
	}

	private List<RankingRow> buildRankingRows() {
		List<LabelledRow> labelled = labelledRows();
		if (labelled.isEmpty()) {
			return Collections.emptyList();
		}
		int columnStart = dataDetail.getRows().size();
		int rowStart = dataDetail.getColumns().size();
		List<Integer> columns = resolvePlottableDataColumns(dataDetail.getOlapData().get(rowStart - 1), columnStart);
		if (columns.isEmpty()) {
			return Collections.emptyList();
		}
		int n = getSetting() != null ? getSetting().getColumnCount() : 0;
		int coordinate = n > 0 && n <= columns.size() ? columns.get(n - 1) : columns.get(0);
		List<Double> values = new ArrayList<>();
		List<String> texts = new ArrayList<>();
		for (LabelledRow r : labelled) {
			values.add(resolveRawValueByCoordinate(r.row(), coordinate));
			String[] data = r.row().getData();
			texts.add(data != null && coordinate < data.length && data[coordinate] != null ? data[coordinate].trim() : "");
		}
		double[] shares = rankingShares(values);
		List<RankingRow> rows = new ArrayList<>();
		for (int i = 0; i < labelled.size(); i++) {
			rows.add(new RankingRow(labelled.get(i).name(), labelled.get(i).meta(), values.get(i), texts.get(i), shares[i]));
		}
		return rows;
	}

	/** Bar lengths in percent of the largest value; empty and negative values get none (and so does everything when no value is positive). */
	static double[] rankingShares(List<Double> values) {
		double max = 0;
		for (Double v : values) {
			if (v != null && v > max) {
				max = v;
			}
		}
		double[] shares = new double[values.size()];
		for (int i = 0; i < shares.length; i++) {
			Double v = values.get(i);
			shares[i] = max > 0 && v != null && v > 0 ? Math.round(v / max * 1000.0) / 10.0 : 0;
		}
		return shares;
	}

	/**
	 * The bars' colour: the series colour a one-column bar chart of the same setting would get (the palette's, or the
	 * theme's), so the ranking looks as before. The theme decides how to use it (the portal's flat bars).
	 */
	public String getRankingColour() {
		String[] palette = palette();
		int n = getSetting() != null ? getSetting().getColumnCount() : 0;
		return n > 0 && !PageThemes.currentSingleSeriesFirstColour() ? palette[(n - 1) % palette.length] : palette[0];
	}

	/** The bars' fill without a theme: the series colour light, as a bar chart's. */
	public String getRankingFill() {
		return withAlpha(getRankingColour(), 0.35);
	}

	/** A ranking row's number as the list shows it: 01., 02., ... */
	public String rank(int index) {
		return String.format("%02d.", index + 1);
	}

	/**
	 * The widget is not shown: its View has fewer data rows than the setting's minimum (0 = no minimum), e.g. a
	 * "top 10" that only makes sense from the second row on. Counted before the row count cuts the rows. The
	 * designer shows such a widget all the same, so that it stays configurable.
	 */
	public boolean isBelowMinRows() {
		int minRows = getSetting() != null ? getSetting().getMinRows() : 0;
		if (minRows <= 0 || dataDetail == null || dataDetail.getOlapData() == null) {
			return false;
		}
		int rowStart = dataDetail.getColumns() == null ? 0 : dataDetail.getColumns().size();
		return levelRows(rowStart, false).size() < minRows;
	}

	/**
	 * The widget has nothing to show: a chart without a value other than 0 (no rows, or only empty and zero cells, e.g.
	 * a selection in another widget that matches no sales), an event list or a ranking without rows. The dashboard then
	 * shows the no-data placeholder in place of an empty plot (analyticsChartTree.xhtml). Tables have their own empty
	 * message; KPI cards show their labels with empty values.
	 */
	public boolean isNoData() {
		if (isEventList()) {
			return getEventRows().isEmpty();
		}
		if (isRanking()) {
			return getRankingRows().isEmpty();
		}
		if (isChartJs()) {
			return !hasPlottedValue(getPrimeChartConfig());
		}
		return false;
	}

	/** A Chart.js config holds a value other than 0: a number, or an XY/bubble point's y (or r). */
	static boolean hasPlottedValue(String config) {
		if (config == null || config.isEmpty()) {
			return false;
		}
		try {
			for (JsonNode dataset : CHART_MAPPER.readTree(config).path("data").path("datasets")) {
				for (JsonNode value : dataset.path("data")) {
					JsonNode number = value.isObject() ? value.path("y") : value;
					if (number.isNumber() && Math.abs(number.asDouble()) > NEGATIVE_EPSILON) {
						return true;
					}
					if (value.isObject() && value.path("r").isNumber() && Math.abs(value.path("r").asDouble()) > NEGATIVE_EPSILON) {
						return true;
					}
				}
			}
			return false;
		} catch (Exception e) {
			return true; // unreadable: let the chart show what it can
		}
	}

	public boolean isEventList() {
		return ChartType.EVENT_LIST.getIndex().equals(getChartType());
	}

	/** One row of an {@link ChartType#EVENT_LIST}: {@code value} (0..100) is null without a progress column. */
	public record EventRow(String name, String meta, Integer value, String progressLabel) {
	}

	/**
	 * The rows of an {@link ChartType#EVENT_LIST} widget: one per View row (row level/row count applied, so the
	 * View's sort decides which come first); name = the row's labels, meta = its attribute columns (e.g. dates),
	 * bar = the progress column (a percentage cell), labelled with that column's header.
	 */
	public List<EventRow> getEventRows() {
		if (eventRows == null) {
			eventRows = buildEventRows();
		}
		return eventRows;
	}

	private List<EventRow> buildEventRows() {
		List<LabelledRow> labelled = labelledRows();
		if (labelled.isEmpty()) {
			return Collections.emptyList();
		}
		OlapDataRow headerRow = dataDetail.getOlapData().get(dataDetail.getColumns().size() - 1);
		Integer progress = getProgressCoordinate();
		String progressLabel = progress == null ? null : resolveHeaderLabel(headerRow, progress);
		List<EventRow> rows = new ArrayList<>();
		for (LabelledRow r : labelled) {
			rows.add(new EventRow(r.name(), r.meta(), progress == null ? null : progressPercent(r.row(), progress), progressLabel));
		}
		return rows;
	}

	/** A View row the widget shows, with its name (the row labels) and its attribute columns (meta) as one line. */
	private record LabelledRow(OlapDataRow row, String name, String meta) {
	}

	/**
	 * The rows of a list widget (event list, ranking): one per View row (row level/row count applied, so the View's
	 * sort decides which come first); name = the row's labels, meta = its attribute columns (e.g. dates).
	 */
	private List<LabelledRow> labelledRows() {
		if (dataDetail == null || dataDetail.getOlapData() == null || dataDetail.getOlapData().isEmpty()) {
			return Collections.emptyList();
		}
		int columnStart = dataDetail.getRows() == null ? 0 : dataDetail.getRows().size();
		int rowStart = dataDetail.getColumns() == null ? 0 : dataDetail.getColumns().size();
		if (columnStart <= 0 || rowStart <= 0 || dataDetail.getOlapData().size() <= rowStart - 1) {
			return Collections.emptyList();
		}
		OlapDataRow headerRow = dataDetail.getOlapData().get(rowStart - 1);
		List<Integer> attributeColumns = new ArrayList<>();
		for (int j = columnStart; j < headerRow.size(); j++) {
			ElementInfo info = headerRow.getElementInfo(j);
			if (info != null && info.isAttributeColumn()) {
				attributeColumns.add(j);
			}
		}
		List<LabelledRow> rows = new ArrayList<>();
		for (int i : resolveAcceptedRows(rowStart)) {
			OlapDataRow row = rows().get(i);
			row.initFromInfo();
			String[] data = row.getData();
			String name = "";
			for (int d = 0; d < columnStart; d++) {
				// the cell as the table shows it: the element label helper appends the attribute columns' values
				String label = data != null && d < data.length && data[d] != null ? data[d] : resolveSeriesLabel(row, d);
				name = KpiCards.join(name, label);
			}
			List<String> meta = new ArrayList<>();
			for (int j : attributeColumns) {
				String text = data != null && j < data.length && data[j] != null ? data[j].trim() : "";
				if (!text.isEmpty() && !meta.contains(text)) { // e.g. a one-day event's from and to
					meta.add(text);
				}
			}
			rows.add(new LabelledRow(row, name, String.join(" · ", meta)));
		}
		return rows;
	}

	/**
	 * EVENT_LIST widgets: coordinate (index into a row's data) of the progress column -- the setting's column count as
	 * a 1-based number among the View's value columns, 0 = none -- or null. Its cells hold a percentage (0..100),
	 * shown as each row's bar.
	 */
	public Integer getProgressCoordinate() {
		if (getSetting() == null || typeGroup(getChartType()) != 0 || getSetting().getColumnCount() <= 0 || dataDetail == null
				|| dataDetail.getOlapData() == null || dataDetail.getOlapData().isEmpty()) {
			return null;
		}
		int columnStart = dataDetail.getRows() == null ? 0 : dataDetail.getRows().size();
		int rowStart = dataDetail.getColumns() == null ? 0 : dataDetail.getColumns().size();
		if (columnStart <= 0 || rowStart <= 0 || dataDetail.getOlapData().size() <= rowStart - 1) {
			return null;
		}
		List<Integer> columns = resolvePlottableDataColumns(dataDetail.getOlapData().get(rowStart - 1), columnStart);
		int n = getSetting().getColumnCount();
		return n <= columns.size() ? columns.get(n - 1) : null;
	}

	/** A progress cell's fill: the cell's value rounded and clamped to 0..100; 0 for an empty cell. */
	public int progressPercent(OlapDataRow row, Integer coordinate) {
		Double raw = coordinate == null ? null : resolveRawValueByCoordinate(row, coordinate);
		return raw == null ? 0 : (int) Math.max(0, Math.min(100, Math.round(raw)));
	}

	/**
	 * TABLE widgets: status of a row's badge ({@code good}/{@code warn}/{@code crit}), or null for no badge.
	 * Placeholder: the rule that sets a row's status is not defined yet, so no row has a badge and nothing renders one;
	 * where it appears (the design's own status column) is decided together with the rule.
	 */
	public String badgeStatus(OlapDataRow row) {
		return null;
	}

	public boolean isKpi() {
		return ChartType.KPI.getIndex().equals(getChartType());
	}

	/** The cards of a {@link ChartType#KPI} widget, see {@link KpiCards} for the convention. */
	public List<KpiCards.Card> getKpiCards() {
		if (kpiCards == null) {
			kpiCards = buildKpiCards();
		}
		return kpiCards;
	}

	/** The cards per line of a KPI widget, all cards in one line with the setting's 0. */
	public int getKpiColumns() {
		int configured = getSetting() != null ? getSetting().getKpiColumns() : 0;
		return configured > 0 ? configured : Math.max(1, getKpiCards().size());
	}

	private List<KpiCards.Card> buildKpiCards() {
		if (dataDetail == null || dataDetail.getOlapData() == null || dataDetail.getOlapData().isEmpty()) {
			return Collections.emptyList();
		}
		int columnStart = dataDetail.getRows() == null ? 0 : dataDetail.getRows().size();
		int rowStart = dataDetail.getColumns() == null ? 0 : dataDetail.getColumns().size();
		if (columnStart <= 0 || rowStart <= 0 || dataDetail.getOlapData().size() <= rowStart - 1) {
			return Collections.emptyList();
		}
		List<Integer> columns = resolvePlottableDataColumns(dataDetail.getOlapData().get(rowStart - 1), columnStart);
		List<Integer> rows = resolveAcceptedRows(rowStart);
		// labels over every header line / row dimension, so a measure x period layout names both
		List<String> columnLabels = new ArrayList<>();
		List<String> columnInfos = new ArrayList<>();
		for (int j : columns) {
			String label = "";
			String info = "";
			for (int h = 0; h < rowStart; h++) {
				label = KpiCards.join(label, resolveHeaderLabel(dataDetail.getOlapData().get(h), j));
				info = KpiCards.joinInfo(info, describe(dataDetail.getOlapData().get(h).getElementInfo(j)));
			}
			columnLabels.add(label);
			columnInfos.add(info);
		}
		List<String> rowLabels = new ArrayList<>();
		List<String> rowInfos = new ArrayList<>();
		KpiCards.Cell[][] cells = new KpiCards.Cell[rows.size()][columns.size()];
		for (int r = 0; r < rows.size(); r++) {
			OlapDataRow row = rows().get(rows.get(r));
			row.initFromInfo();
			String label = "";
			String info = "";
			for (int d = 0; d < columnStart; d++) {
				label = KpiCards.join(label, resolveSeriesLabel(row, d));
				info = KpiCards.joinInfo(info, describe(row.getElementInfo(d)));
			}
			rowLabels.add(label);
			rowInfos.add(info);
			for (int c = 0; c < columns.size(); c++) {
				int j = columns.get(c);
				String[] data = row.getData();
				cells[r][c] = new KpiCards.Cell(resolveRawValueByCoordinate(row, j), data != null && j < data.length ? data[j] : null);
			}
		}
		boolean swapAxes = Boolean.TRUE.equals(getSetting() != null ? getSetting().getSwapAxes() : Boolean.FALSE);
		boolean pairs = getSetting() != null && getSetting().getColumnCount() == 2;
		boolean hideNegative = getSetting() != null && getSetting().isHideNegative();
		boolean measuresOnRows = dataDetail.getRows().stream().anyMatch(DynamicDimension::isMeasuresDimension);
		boolean measuresOnColumns = dataDetail.getColumns().stream().anyMatch(DynamicDimension::isMeasuresDimension);
		KpiCards.dropSharedParts(rowLabels, columnLabels, pairs, measuresOnRows, measuresOnColumns);
		return KpiCards.build(rowLabels, columnLabels, rowInfos, columnInfos, cells, swapAxes, pairs, hideNegative, resolveChartLocale());
	}

	/**
	 * The description of the dynamic element behind a row or column element (a global one, or one of this View),
	 * or null: a cube element has none.
	 */
	private String describe(ElementInfo info) {
		try {
			if (info == null || info.getElement() == null || info.getDimWrapper() == null || info.getDimWrapper().getManagedDimension() == null) {
				return null;
			}
			String name = info.getElement().getName();
			Object viewId = dataDetail.getView() == null ? null : dataDetail.getView().getId();
			for (DynamicElement element : info.getDimWrapper().getManagedDimension().getDynamicElements()) {
				boolean ofThisView = element.getView() == null || (viewId != null && viewId.equals(element.getView().getId()));
				if (ofThisView && name.equals(element.getPrefix() + element.getName())) {
					return element.getDescription();
				}
			}
		} catch (RuntimeException e) {
			// no description is no reason to lose the cards
		}
		return null;
	}

	public boolean isMultiAxisAvailable() {
		Integer chartType = getChartType();
		if (chartType == null || chartType != 2) {
			return false;
		}
		return getRenderableDatasetCount() == 2;
	}

	private int getRenderableDatasetCount() {
		if (dataDetail == null || dataDetail.getOlapData() == null || dataDetail.getOlapData().isEmpty()) {
			return 0;
		}

		int columnStart = dataDetail.getRows() == null ? 0 : dataDetail.getRows().size();
		int rowStart = dataDetail.getColumns() == null ? 0 : dataDetail.getColumns().size();
		if (columnStart <= 0 || rowStart <= 0 || dataDetail.getOlapData().size() <= rowStart - 1) {
			return 0;
		}

		OlapDataRow headerRow = dataDetail.getOlapData().get(rowStart - 1);
		List<Integer> plottedColumns = resolvePlottableDataColumns(headerRow, columnStart);
		boolean swapData = Boolean.TRUE.equals(getSetting() != null ? getSetting().getSwapData() : Boolean.FALSE);
		int count = 0;

		if (swapData) {
			count = dataDetail.getOlapData().size() - rowStart;
		} else {
			count = plottedColumns.size();
		}

		return count;
	}

	private List<String> buildPrimeChartConfigs() {
		String baseConfig = getPrimeChartConfig();
		if (baseConfig == null || baseConfig.isEmpty()) {
			return Collections.emptyList();
		}

		try {
			ObjectNode root = (ObjectNode) CHART_MAPPER.readTree(baseConfig);
			String type = root.path("type").asText("");
			if (!("pie".equals(type) || "doughnut".equals(type) || "polarArea".equals(type))) {
				return Collections.singletonList(baseConfig);
			}

			ObjectNode data = root.has("data") && root.get("data").isObject() ? (ObjectNode) root.get("data") : root.putObject("data");
			ArrayNode datasets = data.has("datasets") && data.get("datasets").isArray() ? (ArrayNode) data.get("datasets") : CHART_MAPPER.createArrayNode();
			if (datasets.size() <= 1) {
				return Collections.singletonList(baseConfig);
			}
			if (isNegativeInnerCircularPair(datasets)) {
				return Collections.singletonList(baseConfig);
			}

			List<String> configs = new ArrayList<>();
			int maxCharts = Math.max(1, getCircularChartColumns());
			for (int i = 0; i < datasets.size() && i < maxCharts; i++) {
				ObjectNode dataset = (ObjectNode) datasets.get(i);
				String measureLabel = safeText(dataset.path("label").asText(""));
				ObjectNode split = root.deepCopy();
				ObjectNode splitData = split.has("data") && split.get("data").isObject() ? (ObjectNode) split.get("data") : split.putObject("data");
				ArrayNode splitLabels = splitData.has("labels") && splitData.get("labels").isArray() ? (ArrayNode) splitData.get("labels")
						: splitData.putArray("labels");
				Map<String, String> preferredLabelColors = extractCircularLabelColors(splitLabels, dataset);
				ArrayNode splitDatasets = splitData.putArray("datasets");
				splitDatasets.add(dataset.deepCopy());
				if (hasNegativeValues(splitDatasets)) {
					normalizeCircularNegativeInner(splitDatasets);
				}
				Integer compression = getSetting() != null ? getSetting().getCompression() : 0;
				if (compression != null && compression > 0) {
					applyCircularCompressionToDatasets(splitLabels, splitDatasets, compression.intValue());
				}
				applyPreferredCircularColors(splitLabels, splitDatasets, preferredLabelColors);
				applyCircularSplitMeasureLabel(split, measureLabel, splitDatasets);
				configs.add(CHART_MAPPER.writeValueAsString(split));
			}
			return configs;
		} catch (Exception e) {
			return Collections.singletonList(baseConfig);
		}
	}

	private String buildPrimeChartConfig() {
		try {
			Integer chartType = getChartType();
			ObjectNode root = CHART_MAPPER.createObjectNode();
			String primeType = mapPrimeChartType(chartType);
			root.put("type", primeType);

			ObjectNode data = root.putObject("data");
			ArrayNode labels = data.putArray("labels");
			ArrayNode datasets = data.putArray("datasets");

			ObjectNode options = root.putObject("options");
			options.put("responsive", true);
			options.put("maintainAspectRatio", false);
			ObjectNode plugins = options.putObject("plugins");
			applyTitleOptions(plugins);

			if (dataDetail == null || dataDetail.getOlapData() == null || dataDetail.getOlapData().isEmpty()) {
				return CHART_MAPPER.writeValueAsString(root);
			}

			int columnStart = dataDetail.getRows() == null ? 0 : dataDetail.getRows().size();
			int rowStart = dataDetail.getColumns() == null ? 0 : dataDetail.getColumns().size();
			if (columnStart <= 0 || rowStart <= 0 || dataDetail.getOlapData().size() <= rowStart - 1) {
				return CHART_MAPPER.writeValueAsString(root);
			}

			OlapDataRow headerRow = dataDetail.getOlapData().get(rowStart - 1);
			List<Integer> plottedColumns = resolvePlottableDataColumns(headerRow, columnStart);
			boolean swapData = Boolean.TRUE.equals(getSetting() != null ? getSetting().getSwapData() : Boolean.FALSE);

			int configuredColumnCount = getSetting() != null ? getSetting().getColumnCount() - 1 : -1;
			if (configuredColumnCount >= 0 && plottedColumns.size() > configuredColumnCount) {
				plottedColumns = Arrays.asList(plottedColumns.get(configuredColumnCount));
			}

			List<Integer> acceptedRows = resolveAcceptedRows(rowStart);

			if (swapData) {
				for (int j : plottedColumns) {
					labels.add(safeText(resolveHeaderLabel(headerRow, j)));
				}

				for (int i : acceptedRows) {
					OlapDataRow row = rows().get(i);
					ObjectNode ds = datasets.addObject();
					ds.put("label", safeText(resolveSeriesLabel(row, columnStart - 1)));
					ArrayNode values = ds.putArray("data");
					for (int j : plottedColumns) {
						Double raw = resolveRawValueByCoordinate(row, j);
						if (raw == null) {
							values.addNull();
						} else {
							values.add(raw);
						}
					}
				}
			} else {
				for (int i : acceptedRows) {
					OlapDataRow row = rows().get(i);
					labels.add(safeText(resolveSeriesLabel(row, columnStart - 1)));
				}

				for (int j : plottedColumns) {
					ObjectNode ds = datasets.addObject();
					ds.put("label", safeText(resolveHeaderLabel(headerRow, j)));
					ArrayNode values = ds.putArray("data");
					for (int i : acceptedRows) {
						OlapDataRow row = rows().get(i);
						Double raw = resolveRawValueByCoordinate(row, j);
						if (raw == null) {
							values.addNull();
						} else {
							values.add(raw);
						}
					}
				}
			}

			appendRest(rowStart, plottedColumns, swapData, labels, datasets);
			normalizeCircularDataset(primeType, labels, datasets);
			if (isCircularChartType(chartType)) {
				Integer compression = getSetting() != null ? getSetting().getCompression() : 0;
				if (compression != null && compression > 0) {
					applyCircularCompressionToDatasets(labels, datasets, compression.intValue());
				}
			} else if (isLinearCompressionChartType(chartType)) {
				Integer compression = getSetting() != null ? getSetting().getCompression() : 0;
				if (compression != null && compression > 0) {
					applyLinearCompressionToDatasets(labels, datasets, compression.intValue());
				}
			}
			applyValueAggregation(chartType, datasets);
			XAxisValues xyAxisValues = normalizeXYDatasets(chartType, labels, datasets);
			applyDatasetStyling(primeType, chartType, labels, datasets);
			boolean swapAxes = Boolean.TRUE.equals(getSetting() != null ? getSetting().getSwapAxes() : Boolean.FALSE);
			applyTypeOptions(options, chartType, xyAxisValues != null && xyAxisValues.categoryLike, swapAxes, datasets.size());
			applyNumberFormatOptions(options, chartType, resolveMeasurePattern(), datasets);
			Integer legendCriterium = isCircularChartType(chartType) ? labels.size() : datasets.size();
			plugins.putObject("legend").put("display", getSetting().getShowLegend() >= legendCriterium);
			return CHART_MAPPER.writeValueAsString(root);
		} catch (Exception e) {
			return "{\"type\":\"bar\",\"data\":{\"labels\":[],\"datasets\":[]},\"options\":{\"responsive\":true,\"maintainAspectRatio\":false}}";
		}
	}

	private void applyValueAggregation(Integer chartType, ArrayNode datasets) {
		if (chartType == null || (chartType > 3)) {
			return;
		}
		if (!Boolean.TRUE.equals(getSetting() != null ? getSetting().getAggregateValues() : Boolean.FALSE)) {
			return;
		}
		for (int i = 0; i < datasets.size(); i++) {
			ObjectNode ds = (ObjectNode) datasets.get(i);
			ArrayNode values = ds.has("data") && ds.get("data").isArray() ? (ArrayNode) ds.get("data") : CHART_MAPPER.createArrayNode();
			double running = 0.0;
			ArrayNode aggregated = CHART_MAPPER.createArrayNode();
			for (int j = 0; j < values.size(); j++) {
				if (values.get(j) == null || values.get(j).isNull()) {
					aggregated.addNull();
				} else {
					running += values.get(j).doubleValue();
					aggregated.add(running);
				}
			}
			ds.set("data", aggregated);
		}
	}

	private void applyCircularSplitMeasureLabel(ObjectNode splitConfig, String measureLabel, ArrayNode datasets) {
		if (splitConfig == null || measureLabel == null || measureLabel.trim().isEmpty()) {
			return;
		}

		double total = 0d;
		if (datasets != null) {
			for (int i = 0; i < datasets.size(); i++) {
				ObjectNode dataset = (ObjectNode) datasets.get(i);
				ArrayNode values = dataset.has("data") && dataset.get("data").isArray() ? (ArrayNode) dataset.get("data") : CHART_MAPPER.createArrayNode();
				for (int j = 0; j < values.size(); j++) {
					total += readNumeric(values, j);
				}
			}
		}

		ObjectNode options = splitConfig.has("options") && splitConfig.get("options").isObject() ? (ObjectNode) splitConfig.get("options")
				: splitConfig.putObject("options");
		ObjectNode plugins = options.has("plugins") && options.get("plugins").isObject() ? (ObjectNode) options.get("plugins") : options.putObject("plugins");
		ObjectNode subtitle = plugins.has("subtitle") && plugins.get("subtitle").isObject() ? (ObjectNode) plugins.get("subtitle")
				: plugins.putObject("subtitle");
		subtitle.put("display", true);
		subtitle.put("text", measureLabel + ": " + formatCircularTotal(total, measureLabel));
		subtitle.putObject("font").put("size", 14).put("weight", "bold");
	}

	/** The total of one circle of a split circular chart, in its own measure's pattern (the circles show different measures). */
	private String formatCircularTotal(double total, String measureLabel) {
		Locale locale = resolveChartLocale();
		String pattern = resolveMeasurePatternForLabel(measureLabel);
		if (pattern == null && dataDetail != null && dataDetail.getView() != null) {
			pattern = dataDetail.getView().getNumberFormat();
		}
		try {
			NumberFormat format;
			if (pattern != null && !pattern.trim().isEmpty()) {
				DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(locale);
				format = new DecimalFormat(pattern, symbols);
			} else {
				format = NumberFormat.getNumberInstance(locale);
			}
			return format.format(total);
		} catch (Exception e) {
			return Double.toString(total);
		}
	}

	private String mapPrimeChartType(Integer chartType) {
		if (chartType == null) {
			return "bar";
		}
		switch (chartType) {
			case 2:
			case 3:
			case 4:
			case 5:
				return "line";
			case 6:
				return "pie";
			case 7:
				return "doughnut";
			case 8:
				return "polarArea";
			default:
				return "bar";
		}
	}

	private boolean isCircularChartType(Integer chartType) {
		return chartType != null && (chartType == 6 || chartType == 7 || chartType == 8);
	}

	private boolean isLinearCompressionChartType(Integer chartType) {
		return chartType != null && (chartType == 0 || chartType == 1 || chartType == 2 || chartType == 3 || chartType == 4 || chartType == 5);
	}

	private boolean hasNegativeValues(ArrayNode datasets) {
		for (int i = 0; i < datasets.size(); i++) {
			ObjectNode dataset = (ObjectNode) datasets.get(i);
			ArrayNode values = dataset.has("data") && dataset.get("data").isArray() ? (ArrayNode) dataset.get("data") : CHART_MAPPER.createArrayNode();
			for (int j = 0; j < values.size(); j++) {
				if (values.get(j) != null && values.get(j).isNumber() && values.get(j).doubleValue() < -NEGATIVE_EPSILON) {
					return true;
				}
			}
		}
		return false;
	}

	private void normalizeCircularNegativeInner(ArrayNode datasets) {
		ArrayNode positive = CHART_MAPPER.createArrayNode();
		ArrayNode negative = CHART_MAPPER.createArrayNode();

		for (int i = 0; i < datasets.size(); i++) {
			ObjectNode dataset = (ObjectNode) datasets.get(i);
			ArrayNode values = dataset.has("data") && dataset.get("data").isArray() ? (ArrayNode) dataset.get("data") : CHART_MAPPER.createArrayNode();

			ObjectNode posDs = dataset.deepCopy();
			ObjectNode negDs = dataset.deepCopy();
			ArrayNode posData = CHART_MAPPER.createArrayNode();
			ArrayNode negData = CHART_MAPPER.createArrayNode();
			boolean hasPos = false;
			boolean hasNeg = false;

			for (int j = 0; j < values.size(); j++) {
				double value = values.get(j) != null && values.get(j).isNumber() ? values.get(j).doubleValue() : 0d;
				if (value < -NEGATIVE_EPSILON) {
					posData.add(0d);
					negData.add(Math.abs(value));
					hasNeg = true;
				} else {
					posData.add(Math.abs(value) <= NEGATIVE_EPSILON ? 0d : value);
					negData.add(0d);
					if (value > NEGATIVE_EPSILON) {
						hasPos = true;
					}
				}
			}

			posDs.set("data", posData);
			negDs.set("data", negData);
			String baseLabel = safeText(dataset.path("label").asText(""));
			if (baseLabel.isEmpty()) {
				baseLabel = "Values";
			}
			posDs.put("label", baseLabel);
			negDs.put("label", baseLabel + " (neg)");

			if (hasPos) {
				positive.add(posDs);
			}
			if (hasNeg) {
				negative.add(negDs);
			}
		}

		datasets.removeAll();
		datasets.addAll(positive);
		datasets.addAll(negative);
	}

	private String resolveHeaderLabel(OlapDataRow row, int index) {
		ElementInfo info = row.getElementInfo(index);
		if (info != null && info.getDimWrapper() != null && info.getDimWrapper().getSelectionHandler() != null) {
			return info.toString(info.getDimWrapper().getSelectionHandler().getAttribute());
		}
		String[] data = row.getData();
		if (data != null && index >= 0 && index < data.length) {
			return data[index];
		}
		return "";
	}

	private String resolveSeriesLabel(OlapDataRow row, int index) {
		return resolveHeaderLabel(row, index);
	}

	private List<Integer> resolvePlottableDataColumns(OlapDataRow dataRow, int columnStart) {
		List<Integer> columns = new ArrayList<>();

		if (dataRow == null) {
			return columns;
		}

		int configuredColumnLevel = getSetting() != null && getSetting().getColumnLevel() != null ? getSetting().getColumnLevel() : 0;

		for (int j = columnStart; j < dataRow.size(); j++) {
			ElementInfo info = dataRow.getElementInfo(j);
			if (info != null && info.isAttributeColumn()) {
				continue;
			}
			if (configuredColumnLevel > 0) {
				if (info == null || info.getLevel() == null || info.getLevel().intValue() != configuredColumnLevel) {
					continue;
				}
			}
			columns.add(j);
		}

		return columns;
	}

	private Double resolveRawValueByCoordinate(OlapDataRow row, int coordinateIndex) {
		if (row == null) {
			return null;
		}
		row.initFromInfo();
		if (coordinateIndex < 0 || coordinateIndex >= row.size()) {
			return null;
		}

		// Fast path for regular row layouts.
		int rawIndex = coordinateIndex - row.getRawDataOffset();
		if (rawIndex >= 0) {
			Double value = row.getRawValue(rawIndex);
			if (value != null) {
				return value;
			}
		}
		return row.getRawValue(rawIndex);
	}

	/**
	 * The View's rows and, after them, the rows its own row limit (maxRows) left out ({@link LayoutDetail#getCutRows()}),
	 * sorted as the View sorts them. The indexes of {@link #resolveAcceptedRows} point into this list; a widget shows
	 * the cut rows only as its "Rest" ({@link #appendRest}) or among its bottom rows ({@link #isBottom()}). Built again
	 * whenever the widget's data is new (a selection, a filter, a search): the chart lives as long as its widget, and a
	 * list kept from the first calculation drew that calculation's values at the indexes of the current rows
	 * (the pies showed the first row of a search instead of the clicked one, or nothing).
	 */
	private List<OlapDataRow> rows() {
		List<OlapDataRow> data = dataDetail.getOlapData();
		List<OlapDataRow> cut = dataDetail.getCutRows();
		if (allRows == null || data != allRowsData || cut != allRowsCut) {
			allRowsData = data;
			allRowsCut = cut;
			if (cut == null || cut.isEmpty()) {
				allRows = data;
			} else {
				allRows = new ArrayList<>(data);
				allRows.addAll(cut);
			}
		}
		return allRows;
	}

	/** Data rows the widget shows: the setting's row level (0 = all) and row count (0 = all) applied. */
	private List<Integer> resolveAcceptedRows(int rowStart) {
		return resolveAcceptedRows(rowStart, getSetting() != null ? getSetting().getRowCount() : 0);
	}

	/**
	 * The rows the widget shows, as indexes into {@link #rows()}: the first {@code configuredRowCount} rows of the View at
	 * the setting's row level (0 = all), or, while the reader shows the bottom rows ({@link #isBottom()}), the rows with
	 * the lowest values.
	 */
	private List<Integer> resolveAcceptedRows(int rowStart, int configuredRowCount) {
		if (isBottom()) {
			return bottomRows(rowStart, configuredRowCount);
		}
		List<Integer> acceptedRows = levelRows(rowStart, false);
		return configuredRowCount > 0 && acceptedRows.size() > configuredRowCount ? new ArrayList<>(acceptedRows.subList(0, configuredRowCount))
				: acceptedRows;
	}

	/** The rows at the setting's row level (0 = all) in the View's order, the cut ones too with {@code withCut}. */
	private List<Integer> levelRows(int rowStart, boolean withCut) {
		int configuredRowLevel = getSetting() != null && getSetting().getRowLevel() != null ? getSetting().getRowLevel() : 0;
		List<OlapDataRow> rows = withCut ? rows() : dataDetail.getOlapData();
		List<Integer> result = new ArrayList<>();
		for (int i = rowStart; i < rows.size(); i++) {
			if (configuredRowLevel > 0) {
				ElementInfo firstDimElement = rows.get(i).getElementInfo(0);
				if (firstDimElement == null || firstDimElement.getLevel() == null || firstDimElement.getLevel().intValue() != configuredRowLevel) {
					continue;
				}
			}
			result.add(i);
		}
		return result;
	}

	/**
	 * The widget shows its bottom rows: the reader switched to them ({@link ChartViewSetting#isBottomShown()}) on a
	 * chart, an event list or a ranking.
	 */
	public boolean isBottom() {
		return getSetting() != null && getSetting().isBottomShown() && (isChartJs() || isRanking() || isEventList());
	}

	/**
	 * The bottom rows: all rows at the row level, the cut ones too, sorted by the order value from the lowest
	 * up (negative ones, e.g. more cancellations than sales, first), without the rows whose value is empty or 0 (or the
	 * lowest would be rows without any sales), then the row count. The order value is the column the widget draws (its
	 * "Column Select"/"Value Column", else the first value column).
	 */
	private List<Integer> bottomRows(int rowStart, int configuredRowCount) {
		Integer coordinate = orderCoordinate(rowStart);
		if (coordinate == null) {
			return Collections.emptyList();
		}
		List<Integer> indexes = new ArrayList<>();
		List<Double> values = new ArrayList<>();
		for (int i : levelRows(rowStart, true)) {
			indexes.add(i);
			values.add(resolveRawValueByCoordinate(rows().get(i), coordinate));
		}
		List<Integer> result = new ArrayList<>();
		for (int position : lowestPositions(values, configuredRowCount)) {
			result.add(indexes.get(position));
		}
		return result;
	}

	/**
	 * The positions of the lowest values, lowest first (a stable sort: equal values keep their order), leaving out empty
	 * values and 0; at most {@code count} (0 = all).
	 */
	static List<Integer> lowestPositions(List<Double> values, int count) {
		List<Integer> positions = new ArrayList<>();
		for (int i = 0; i < values.size(); i++) {
			Double v = values.get(i);
			if (v != null && !v.isNaN() && Math.abs(v) > NEGATIVE_EPSILON) {
				positions.add(i);
			}
		}
		positions.sort((a, b) -> Double.compare(values.get(a), values.get(b)));
		return count > 0 && positions.size() > count ? new ArrayList<>(positions.subList(0, count)) : positions;
	}

	/** The column the bottom rows are found by: the one the widget draws (Column Select / Value Column), else the first. */
	private Integer orderCoordinate(int rowStart) {
		int columnStart = dataDetail.getRows() == null ? 0 : dataDetail.getRows().size();
		if (rowStart <= 0 || dataDetail.getOlapData().size() < rowStart) {
			return null;
		}
		List<Integer> columns = resolvePlottableDataColumns(dataDetail.getOlapData().get(rowStart - 1), columnStart);
		if (columns.isEmpty()) {
			return null;
		}
		int n = getSetting() != null ? getSetting().getColumnCount() : 0;
		return !isEventList() && n > 0 && n <= columns.size() ? columns.get(n - 1) : columns.get(0);
	}

	/** The switch's labels, "Top {n}" and "Bottom {n}" in the theme's words (widget.order.top, widget.order.bottom). */
	public String getTopLabel() {
		return orderLabel("widget.order.top", "Top {0}");
	}

	public String getBottomLabel() {
		return orderLabel("widget.order.bottom", "Bottom {0}");
	}

	private String orderLabel(String key, String fallback) {
		int n = getSetting() != null && getSetting().getRowCount() != null ? getSetting().getRowCount() : 0;
		try {
			return MessageFormat.format(PageThemes.currentText(key, fallback), n);
		} catch (IllegalArgumentException e) {
			return MessageFormat.format(fallback, n);
		}
	}

	/** The label of the slice, bar or series that sums rows not shown ("Rest", compression): the theme's chart.rest. */
	private static String restLabel() {
		return PageThemes.currentText("chart.rest", "Others");
	}

	/**
	 * A chart that sums its rows keeps its total when its row count or the View's row limit leaves rows out: the
	 * rows not shown become one "Rest". That is a pie, ring or polar area whose slices are the rows, and stacked bars or
	 * lines whose series are the rows (Swap Data). Not for the bottom rows, and not when the rest is empty or 0.
	 */
	private void appendRest(int rowStart, List<Integer> plottedColumns, boolean swapData, ArrayNode labels, ArrayNode datasets) {
		if (!sumsRows(swapData) || plottedColumns.isEmpty()) {
			return;
		}
		Set<Integer> shown = new HashSet<>(resolveAcceptedRows(rowStart));
		double[] sums = new double[plottedColumns.size()];
		boolean any = false;
		for (int i : levelRows(rowStart, true)) {
			if (shown.contains(i)) {
				continue;
			}
			OlapDataRow row = rows().get(i);
			for (int c = 0; c < sums.length; c++) {
				Double raw = resolveRawValueByCoordinate(row, plottedColumns.get(c));
				if (raw != null && !raw.isNaN()) {
					sums[c] += raw;
					any = any || Math.abs(raw) > NEGATIVE_EPSILON;
				}
			}
		}
		if (!any) {
			return;
		}
		if (swapData) {
			ObjectNode rest = datasets.addObject();
			rest.put("label", restLabel());
			ArrayNode values = rest.putArray("data");
			for (double sum : sums) {
				values.add(sum);
			}
		} else {
			labels.add(restLabel());
			for (int c = 0; c < datasets.size() && c < sums.length; c++) {
				((ArrayNode) datasets.get(c).get("data")).add(sums[c]);
			}
		}
	}

	/** The chart adds its rows up: a circular chart with the rows as slices, a stacked one with the rows as series. */
	private boolean sumsRows(boolean swapData) {
		Integer chartType = getChartType();
		if (chartType == null || isBottom()) {
			return false;
		}
		if (isCircularChartType(chartType)) {
			return !swapData;
		}
		return swapData && (ChartType.BARS_ACC.getIndex().equals(chartType) || ChartType.LINES_ACC.getIndex().equals(chartType));
	}

	/** A chart with axes (bars, lines): without data it keeps its empty plot, the no-data text lies over it. */
	public boolean isNoDataOverlay() {
		return isChartJs() && !isCircularChartType(getChartType());
	}

	private String safeText(String value) {
		return value == null ? "" : value;
	}

	private void normalizeCircularDataset(String primeType, ArrayNode labels, ArrayNode datasets) {
		if (!("pie".equals(primeType) || "doughnut".equals(primeType) || "polarArea".equals(primeType))) {
			return;
		}
		if (datasets.size() == 1 && hasNegativeValues(datasets)) {
			normalizeCircularNegativeInner(datasets);
		}
		if (labels.isEmpty() && datasets.size() > 0) {
			int maxSize = 0;
			for (int i = 0; i < datasets.size(); i++) {
				ObjectNode dataset = (ObjectNode) datasets.get(i);
				ArrayNode data = dataset.has("data") && dataset.get("data").isArray() ? (ArrayNode) dataset.get("data") : CHART_MAPPER.createArrayNode();
				maxSize = Math.max(maxSize, data.size());
			}
			for (int i = 0; i < maxSize; i++) {
				labels.add("Value " + (i + 1));
			}
		}
	}

	private void applyCircularCompressionToDatasets(ArrayNode labels, ArrayNode datasets, int compressionPercent) {
		if (labels == null || datasets == null || datasets.isEmpty() || compressionPercent <= 0) {
			return;
		}

		List<CompressionResult> compressedPerDataset = new ArrayList<>();
		Map<String, Integer> unifiedLabelIndex = new LinkedHashMap<>();

		for (int i = 0; i < datasets.size(); i++) {
			if (!(datasets.get(i) instanceof ObjectNode)) {
				continue;
			}
			ObjectNode dataset = (ObjectNode) datasets.get(i);
			CompressionResult result = compressDataset(labels, dataset, compressionPercent);
			compressedPerDataset.add(result);
			for (String label : result.labels) {
				if (!unifiedLabelIndex.containsKey(label)) {
					unifiedLabelIndex.put(label, unifiedLabelIndex.size());
				}
			}
		}

		if (compressedPerDataset.isEmpty()) {
			return;
		}

		ArrayNode unifiedLabels = CHART_MAPPER.createArrayNode();
		for (String label : unifiedLabelIndex.keySet()) {
			unifiedLabels.add(label);
		}

		int dsIndex = 0;
		for (int i = 0; i < datasets.size(); i++) {
			if (!(datasets.get(i) instanceof ObjectNode)) {
				continue;
			}
			ObjectNode dataset = (ObjectNode) datasets.get(i);
			CompressionResult result = compressedPerDataset.get(dsIndex++);

			double[] aligned = new double[unifiedLabelIndex.size()];
			for (int j = 0; j < result.labels.size() && j < result.values.size(); j++) {
				Integer target = unifiedLabelIndex.get(result.labels.get(j));
				if (target != null) {
					aligned[target.intValue()] += result.values.get(j);
				}
			}

			ArrayNode alignedValues = CHART_MAPPER.createArrayNode();
			for (double v : aligned) {
				alignedValues.add(v);
			}
			dataset.set("data", alignedValues);
		}

		labels.removeAll();
		labels.addAll(unifiedLabels);
	}

	private void applyLinearCompressionToDatasets(ArrayNode labels, ArrayNode datasets, int compressionPercent) {
		if (datasets == null || datasets.isEmpty() || compressionPercent <= 0) {
			return;
		}

		int datasetCount = datasets.size();
		int maxPoints = 0;
		double[] totals = new double[datasetCount];
		for (int i = 0; i < datasetCount; i++) {
			if (!(datasets.get(i) instanceof ObjectNode)) {
				continue;
			}
			ObjectNode dataset = (ObjectNode) datasets.get(i);
			ArrayNode values = dataset.has("data") && dataset.get("data").isArray() ? (ArrayNode) dataset.get("data") : CHART_MAPPER.createArrayNode();
			maxPoints = Math.max(maxPoints, values.size());
			double total = 0d;
			for (int j = 0; j < values.size(); j++) {
				total += Math.abs(readNumeric(values, j));
			}
			totals[i] = total;
		}
		if (maxPoints <= 0) {
			return;
		}

		double grandTotal = 0d;
		for (double total : totals) {
			grandTotal += total;
		}
		if (grandTotal <= NEGATIVE_EPSILON) {
			return;
		}

		double compressionThreshold = compressionPercent / 2.0;
		ArrayNode othersData = CHART_MAPPER.createArrayNode();
		for (int i = 0; i < maxPoints; i++) {
			othersData.add(0d);
		}

		ArrayNode retained = CHART_MAPPER.createArrayNode();
		boolean hasOthers = false;

		for (int i = 0; i < datasetCount; i++) {
			ObjectNode dataset = (ObjectNode) datasets.get(i);
			double share = (totals[i] * 100d) / grandTotal;
			if (share < compressionThreshold) {
				ArrayNode values = dataset.has("data") && dataset.get("data").isArray() ? (ArrayNode) dataset.get("data") : CHART_MAPPER.createArrayNode();
				for (int j = 0; j < maxPoints; j++) {
					double current = readNumeric(othersData, j);
					current += readNumeric(values, j);
					othersData.set(j, CHART_MAPPER.getNodeFactory().numberNode(current));
				}
				hasOthers = true;
				continue;
			}
			retained.add(dataset.deepCopy());
		}

		if (!hasOthers) {
			return;
		}

		ObjectNode othersDataset = CHART_MAPPER.createObjectNode();
		othersDataset.put("label", restLabel());
		othersDataset.set("data", othersData);
		retained.add(othersDataset);

		datasets.removeAll();
		datasets.addAll(retained);
	}

	private CompressionResult compressDataset(ArrayNode labels, ObjectNode dataset, int compressionPercent) {
		ArrayNode values = dataset.has("data") && dataset.get("data").isArray() ? (ArrayNode) dataset.get("data") : CHART_MAPPER.createArrayNode();
		if (values.isEmpty() || compressionPercent <= 0) {
			List<String> passthroughLabels = new ArrayList<>();
			List<Double> passthroughValues = new ArrayList<>();
			for (int i = 0; i < values.size(); i++) {
				passthroughLabels.add(resolveLabelAt(labels, i));
				passthroughValues.add(readNumeric(values, i));
			}
			return new CompressionResult(passthroughLabels, passthroughValues);
		}

		int itemCount = Math.max(labels.size(), values.size());
		double totalAbs = 0d;
		for (int i = 0; i < itemCount; i++) {
			totalAbs += Math.abs(readNumeric(values, i));
		}
		if (totalAbs <= NEGATIVE_EPSILON) {
			List<String> passthroughLabels = new ArrayList<>();
			List<Double> passthroughValues = new ArrayList<>();
			for (int i = 0; i < itemCount; i++) {
				passthroughLabels.add(resolveLabelAt(labels, i));
				passthroughValues.add(readNumeric(values, i));
			}
			return new CompressionResult(passthroughLabels, passthroughValues);
		}

		List<String> compressedLabels = new ArrayList<>();
		List<Double> compressedValues = new ArrayList<>();
		double others = 0d;
		boolean hasOthers = false;
		// 100% compression shall mean 50% threshold for individual items, so that the sum of all items below 50% will be compressed into "Others"
		double compressionThreshold = compressionPercent / 2.0;

		for (int i = 0; i < itemCount; i++) {
			double value = readNumeric(values, i);
			double share = (Math.abs(value) * 100d) / totalAbs;
			if (share < compressionThreshold) {
				others += value;
				hasOthers = true;
				continue;
			}
			compressedLabels.add(resolveLabelAt(labels, i));
			compressedValues.add(value);
		}

		if (hasOthers) {
			compressedLabels.add(restLabel());
			compressedValues.add(others);
		}

		return new CompressionResult(compressedLabels, compressedValues);
	}

	private double readNumeric(ArrayNode values, int index) {
		if (values == null || index < 0 || index >= values.size() || values.get(index) == null || values.get(index).isNull()) {
			return 0d;
		}
		if (values.get(index).isNumber()) {
			return values.get(index).doubleValue();
		}
		try {
			return Double.parseDouble(values.get(index).asText());
		} catch (Exception e) {
			return 0d;
		}
	}

	private String resolveLabelAt(ArrayNode labels, int index) {
		if (labels != null && index >= 0 && index < labels.size() && labels.get(index) != null && !labels.get(index).isNull()) {
			return safeText(labels.get(index).asText());
		}
		return "Value " + (index + 1);
	}

	private boolean isNegativeInnerCircularPair(ArrayNode datasets) {
		if (datasets == null || datasets.size() != 2) {
			return false;
		}
		ObjectNode outer = (ObjectNode) datasets.get(0);
		ObjectNode inner = (ObjectNode) datasets.get(1);
		String outerLabel = safeText(outer.path("label").asText(""));
		String innerLabel = safeText(inner.path("label").asText(""));
		if (!innerLabel.endsWith(" (neg)")) {
			return false;
		}
		String base = innerLabel.substring(0, innerLabel.length() - 6);
		if (!base.equals(outerLabel)) {
			return false;
		}

		ArrayNode outerData = outer.has("data") && outer.get("data").isArray() ? (ArrayNode) outer.get("data") : CHART_MAPPER.createArrayNode();
		ArrayNode innerData = inner.has("data") && inner.get("data").isArray() ? (ArrayNode) inner.get("data") : CHART_MAPPER.createArrayNode();
		int size = Math.max(outerData.size(), innerData.size());
		for (int i = 0; i < size; i++) {
			double out = i < outerData.size() && outerData.get(i).isNumber() ? outerData.get(i).doubleValue() : 0d;
			double in = i < innerData.size() && innerData.get(i).isNumber() ? innerData.get(i).doubleValue() : 0d;
			if (out > NEGATIVE_EPSILON && in > NEGATIVE_EPSILON) {
				return false;
			}
		}
		return true;
	}

	private XAxisValues normalizeXYDatasets(Integer chartType, ArrayNode labels, ArrayNode datasets) {
		boolean xy = chartType != null && (chartType == 4 || chartType == 5);
		if (!xy) {
			return null;
		}

		boolean swapData = Boolean.TRUE.equals(getSetting() != null ? getSetting().getSwapData() : Boolean.FALSE);
		XAxisValues axisValues = buildXYAxisValues(labels, isTimeDimensionXAxis(swapData));
		if (axisValues.categoryLike) {
			labels.removeAll();
			for (String label : axisValues.labels) {
				labels.add(safeText(label));
			}
			return axisValues;
		}

		List<Double> xValues = axisValues.values;

		for (int i = 0; i < datasets.size(); i++) {
			ObjectNode ds = (ObjectNode) datasets.get(i);
			ArrayNode values = ds.has("data") && ds.get("data").isArray() ? (ArrayNode) ds.get("data") : CHART_MAPPER.createArrayNode();
			ArrayNode points = CHART_MAPPER.createArrayNode();
			for (int j = 0; j < values.size(); j++) {
				if (values.get(j) == null || values.get(j).isNull()) {
					continue;
				}
				ObjectNode point = CHART_MAPPER.createObjectNode();
				double x = j < xValues.size() ? xValues.get(j) : (double) (j + 1);
				point.put("x", x);
				if (values.get(j).isNumber()) {
					point.put("y", values.get(j).doubleValue());
				} else {
					try {
						point.put("y", Double.parseDouble(values.get(j).asText()));
					} catch (Exception e) {
						continue;
					}
				}
				points.add(point);
			}
			ds.set("data", points);
		}

		labels.removeAll();
		return axisValues;
	}

	private XAxisValues buildXYAxisValues(ArrayNode labels, boolean timeDimensionXAxis) {
		List<Double> numericValues = new ArrayList<>();
		List<Double> dateValues = new ArrayList<>();
		List<String> formattedDateLabels = new ArrayList<>();
		List<String> rawLabels = new ArrayList<>();
		boolean allNumeric = labels.size() > 0;
		boolean allDate = labels.size() > 0;

		for (int i = 0; i < labels.size(); i++) {
			String label = labels.get(i) == null ? null : labels.get(i).asText();
			rawLabels.add(safeText(label));

			Double numeric = parseNumericLabel(label);
			if (numeric == null) {
				allNumeric = false;
			}
			numericValues.add(numeric);

			Double date = parseDateLabel(label);
			if (date == null) {
				allDate = false;
				formattedDateLabels.add(safeText(label));
			} else {
				formattedDateLabels.add(formatDateAxisLabel(label));
			}
			dateValues.add(date);
		}

		List<Double> result = new ArrayList<>();
		if (allDate) {
			for (int i = 0; i < dateValues.size(); i++) {
				result.add(dateValues.get(i));
			}
			return new XAxisValues(result, formattedDateLabels, true);
		}

		if (timeDimensionXAxis) {
			for (int i = 0; i < labels.size(); i++) {
				result.add((double) (i + 1));
			}
			return new XAxisValues(result, rawLabels, true);
		}

		if (allNumeric) {
			for (int i = 0; i < numericValues.size(); i++) {
				result.add(numericValues.get(i));
			}
			return new XAxisValues(result, null, false);
		}

		for (int i = 0; i < labels.size(); i++) {
			result.add((double) (i + 1));
		}
		return new XAxisValues(result, null, false);
	}

	private boolean isTimeDimensionXAxis(boolean swapData) {
		if (dataDetail == null) {
			return false;
		}
		List<DynamicDimension> axisDimensions = swapData ? dataDetail.getColumns() : dataDetail.getRows();
		if (axisDimensions == null) {
			return false;
		}
		for (DynamicDimension dimension : axisDimensions) {
			if (dimension != null && dimension.getManagedDimension() != null && dimension.getManagedDimension().isTimeDimension()) {
				return true;
			}
		}
		return false;
	}

	private Double parseNumericLabel(String label) {
		if (label == null) {
			return null;
		}
		String normalized = label.trim();
		if (normalized.isEmpty()) {
			return null;
		}
		normalized = normalized.replace("\u00A0", "");
		normalized = normalized.replace(" ", "");
		normalized = normalized.replace(',', '.');
		try {
			return Double.parseDouble(normalized);
		} catch (Exception e) {
			return null;
		}
	}

	private Double parseDateLabel(String label) {
		if (label == null) {
			return null;
		}
		String v = label.trim();
		if (v.isEmpty()) {
			return null;
		}
		LocalDate date = parseLocalDateLabel(v);
		if (date != null) {
			return (double) date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
		}

		LocalDateTime dateTime = parseLocalDateTimeLabel(v);
		if (dateTime != null) {
			return (double) dateTime.toInstant(ZoneOffset.UTC).toEpochMilli();
		}

		try {
			return (double) Instant.parse(v).toEpochMilli();
		} catch (Exception e) {
			// ignore
		}
		try {
			return (double) OffsetDateTime.parse(v).toInstant().toEpochMilli();
		} catch (Exception e) {
			// ignore and continue with instant fallbacks
		}

		return null;
	}

	private LocalDate parseLocalDateLabel(String label) {
		try {
			return LocalDate.parse(label);
		} catch (Exception e) {
			// try next formatter
		}

		for (DateTimeFormatter formatter : DATE_LABEL_FORMATTERS) {
			try {
				return LocalDate.parse(label, formatter);
			} catch (Exception e) {
				// try next formatter
			}
		}

		return null;
	}

	private LocalDateTime parseLocalDateTimeLabel(String label) {
		try {
			return LocalDateTime.parse(label);
		} catch (Exception e) {
			// try next formatter
		}

		for (DateTimeFormatter formatter : DATE_TIME_LABEL_FORMATTERS) {
			try {
				return LocalDateTime.parse(label, formatter);
			} catch (Exception e) {
				// try next formatter
			}
		}

		return null;
	}

	private String formatDateAxisLabel(String label) {
		if (label == null) {
			return "";
		}

		String value = label.trim();
		if (value.isEmpty()) {
			return "";
		}

		LocalDate date = parseLocalDateLabel(value);
		if (date != null) {
			return resolveDateAxisFormatter().format(date);
		}

		LocalDateTime dateTime = parseLocalDateTimeLabel(value);
		if (dateTime != null) {
			return resolveDateAxisFormatter().format(dateTime.toLocalDate());
		}

		try {
			return resolveDateAxisFormatter().format(OffsetDateTime.parse(value).toLocalDate());
		} catch (Exception e) {
			// ignore
		}

		try {
			return resolveDateAxisFormatter().format(Instant.parse(value).atOffset(ZoneOffset.UTC).toLocalDate());
		} catch (Exception e) {
			// ignore
		}

		return label;
	}

	private void applyDatasetStyling(String primeType, Integer chartType, ArrayNode labels, ArrayNode datasets) {
		boolean circular = "pie".equals(primeType) || "doughnut".equals(primeType) || "polarArea".equals(primeType);
		boolean filledAccumulatedLine = (chartType != null && (chartType == 3 || chartType == 5))
				&& Boolean.TRUE.equals(getSetting() != null ? getSetting().getFillAccumulatedLineArea() : Boolean.FALSE);
		boolean multiAxis = Boolean.TRUE.equals(getSetting() != null ? getSetting().getMultiAxis() : Boolean.FALSE)
				&& (chartType != null && (chartType == 2 || chartType == 4)) && datasets.size() == 2;
		if (circular && datasets.size() > 1) {
			applyCoherentCircularDatasetColors(labels, datasets);
			return;
		}
		int maxDataPoints = 0;
		boolean isLineChart = chartType != null && (chartType == 2 || chartType == 3);
		if (isLineChart) {
			for (int i = 0; i < datasets.size(); i++) {
				ObjectNode ds = (ObjectNode) datasets.get(i);
				ArrayNode data = ds.has("data") && ds.get("data").isArray() ? (ArrayNode) ds.get("data") : CHART_MAPPER.createArrayNode();
				maxDataPoints = Math.max(maxDataPoints, data.size());
			}
		}
		for (int i = 0; i < datasets.size(); i++) {
			ObjectNode ds = (ObjectNode) datasets.get(i);
			String base = palette()[i % palette().length];
			if (datasets.size() == 1 && getSetting().getColumnCount() > 0 && !PageThemes.currentSingleSeriesFirstColour()) {
				base = palette()[(getSetting().getColumnCount() - 1) % palette().length];
			}
			if (circular) {
				ArrayNode bg = ds.putArray("backgroundColor");
				int n = Math.max(labels.size(), ds.path("data").size());
				for (int j = 0; j < n; j++) {
					bg.add(palette()[j % palette().length]);
				}
			} else {
				ds.put("backgroundColor", withAlpha(base, 0.35));
				ds.put("borderColor", base);
				ds.put("borderWidth", 2);
				int pointRadius = 3;
				if (isLineChart) {
					pointRadius = Math.min(3, Math.max(1, 800 / Math.max(1, maxDataPoints)));
				}
				int pointHoverRadius = 4;
				ds.put("pointRadius", pointRadius);
				ds.put("pointHoverRadius", pointHoverRadius);
				ds.put("fill", filledAccumulatedLine);
				ds.put("backgroundColor", withAlpha(base, filledAccumulatedLine ? 0.22 : 0.35));
				if (multiAxis) {
					ds.put("yAxisID", i == 0 ? "y" : "y1");
				}
			}
		}
	}

	private void applyCoherentCircularDatasetColors(ArrayNode labels, ArrayNode datasets) {
		Set<Integer> globallyUsedPaletteIndexes = new HashSet<>();
		Map<String, Integer> previousDatasetLabelColors = new LinkedHashMap<>();
		int paletteCursor = 0;

		for (int i = 0; i < datasets.size(); i++) {
			ObjectNode ds = (ObjectNode) datasets.get(i);
			ArrayNode data = ds.has("data") && ds.get("data").isArray() ? (ArrayNode) ds.get("data") : CHART_MAPPER.createArrayNode();
			int n = Math.max(labels.size(), data.size());

			Map<String, Integer> currentDatasetLabelColors = new LinkedHashMap<>();

			for (int j = 0; j < n; j++) {
				if (!isDisplayedCircularValue(data, j)) {
					continue;
				}
				String label = resolveLabelAt(labels, j);
				Integer previousColor = previousDatasetLabelColors.get(label);
				if (previousColor != null) {
					currentDatasetLabelColors.put(label, previousColor);
					globallyUsedPaletteIndexes.add(previousColor);
				}
			}

			for (int j = 0; j < n; j++) {
				if (!isDisplayedCircularValue(data, j)) {
					continue;
				}
				String label = resolveLabelAt(labels, j);
				if (currentDatasetLabelColors.containsKey(label)) {
					continue;
				}

				int paletteIndex = pickPreferredPaletteIndex(globallyUsedPaletteIndexes, paletteCursor);
				currentDatasetLabelColors.put(label, paletteIndex);
				globallyUsedPaletteIndexes.add(paletteIndex);
				paletteCursor = (paletteIndex + 1) % palette().length;
			}

			ArrayNode backgroundColors = ds.putArray("backgroundColor");
			for (int j = 0; j < n; j++) {
				String label = resolveLabelAt(labels, j);
				Integer paletteIndex = currentDatasetLabelColors.get(label);
				if (paletteIndex == null) {
					Integer previousColor = previousDatasetLabelColors.get(label);
					paletteIndex = previousColor != null ? previousColor : (j % palette().length);
				}
				backgroundColors.add(palette()[paletteIndex]);
			}

			previousDatasetLabelColors = currentDatasetLabelColors;
		}
	}

	private Map<String, String> extractCircularLabelColors(ArrayNode labels, ObjectNode dataset) {
		Map<String, String> result = new LinkedHashMap<>();
		if (labels == null || dataset == null) {
			return result;
		}

		ArrayNode colors = dataset.has("backgroundColor") && dataset.get("backgroundColor").isArray() ? (ArrayNode) dataset.get("backgroundColor")
				: CHART_MAPPER.createArrayNode();
		int n = Math.min(labels.size(), colors.size());
		for (int i = 0; i < n; i++) {
			if (labels.get(i) == null || labels.get(i).isNull() || colors.get(i) == null || colors.get(i).isNull()) {
				continue;
			}
			String label = safeText(labels.get(i).asText());
			String color = safeText(colors.get(i).asText());
			if (!label.isEmpty() && !color.isEmpty()) {
				result.put(label, color);
			}
		}
		return result;
	}

	private void applyPreferredCircularColors(ArrayNode labels, ArrayNode datasets, Map<String, String> preferredLabelColors) {
		if (labels == null || datasets == null || datasets.isEmpty()) {
			return;
		}
		Map<String, String> preferred = preferredLabelColors == null ? Collections.emptyMap() : preferredLabelColors;

		Set<String> usedColors = new HashSet<>();
		for (String c : preferred.values()) {
			if (c != null && !c.isBlank()) {
				usedColors.add(c);
			}
		}

		for (int i = 0; i < datasets.size(); i++) {
			if (!(datasets.get(i) instanceof ObjectNode)) {
				continue;
			}
			ObjectNode ds = (ObjectNode) datasets.get(i);
			ArrayNode data = ds.has("data") && ds.get("data").isArray() ? (ArrayNode) ds.get("data") : CHART_MAPPER.createArrayNode();
			int n = Math.max(labels.size(), data.size());
			ArrayNode bg = ds.putArray("backgroundColor");

			for (int j = 0; j < n; j++) {
				String label = resolveLabelAt(labels, j);
				String color = preferred.get(label);
				if (color == null || color.isBlank()) {
					color = nextUnusedPaletteColor(usedColors, j);
				}
				bg.add(color);
				usedColors.add(color);
			}
		}
	}

	private String nextUnusedPaletteColor(Set<String> usedColors, int seed) {
		for (int offset = 0; offset < palette().length; offset++) {
			String candidate = palette()[(seed + offset) % palette().length];
			if (!usedColors.contains(candidate)) {
				return candidate;
			}
		}
		return palette()[Math.floorMod(seed, palette().length)];
	}

	private boolean isDisplayedCircularValue(ArrayNode data, int index) {
		if (data == null || index < 0 || index >= data.size()) {
			return false;
		}
		double value = readNumeric(data, index);
		return Math.abs(value) > NEGATIVE_EPSILON;
	}

	private int pickPreferredPaletteIndex(Set<Integer> usedIndexes, int startIndex) {
		int paletteSize = palette().length;
		for (int offset = 0; offset < paletteSize; offset++) {
			int candidate = (startIndex + offset) % paletteSize;
			if (!usedIndexes.contains(candidate)) {
				return candidate;
			}
		}
		return startIndex % paletteSize;
	}

	private void applyTypeOptions(ObjectNode options, Integer chartType, boolean xyCategoryLike, boolean swapAxes, int datasetCount) {
		if (chartType == null) {
			return;
		}
		boolean circular = chartType == 6 || chartType == 7 || chartType == 8;
		if (circular) {
			return;
		}

		ObjectNode scales = options.putObject("scales");
		ObjectNode x = scales.putObject("x");
		ObjectNode y = scales.putObject("y");

		boolean bar = chartType == 0 || chartType == 1;
		if (bar && swapAxes) {
			options.put("indexAxis", "y");
			x.put("beginAtZero", true);
		} else {
			y.put("beginAtZero", true);
		}

		boolean xy = chartType == 4 || chartType == 5;
		if (xy) {
			x.put("offset", false);
			if (xyCategoryLike) {
				x.put("type", "category");
				ObjectNode ticks = x.putObject("ticks");
				ticks.put("maxRotation", 0);
				ticks.put("autoSkip", true);
			} else {
				x.put("type", "linear");
				ObjectNode ticks = x.putObject("ticks");
				ticks.put("precision", 0);
			}

			ObjectNode plugins = options.has("plugins") && options.get("plugins").isObject() ? (ObjectNode) options.get("plugins")
					: options.putObject("plugins");
			ObjectNode tooltip = plugins.has("tooltip") && plugins.get("tooltip").isObject() ? (ObjectNode) plugins.get("tooltip")
					: plugins.putObject("tooltip");
			tooltip.put("mode", "nearest");
			tooltip.put("intersect", false);
		}

		boolean stacked = chartType == 1 || chartType == 3 || chartType == 5;
		if (stacked) {
			x.put("stacked", true);
			y.put("stacked", true);
		}

		boolean multiAxis = Boolean.TRUE.equals(getSetting() != null ? getSetting().getMultiAxis() : Boolean.FALSE) && (chartType == 2 || chartType == 4)
				&& datasetCount == 2;
		if (multiAxis) {
			ObjectNode yRight = scales.putObject("y1");
			yRight.put("position", "right");
			yRight.put("beginAtZero", true);
			yRight.putObject("grid").put("drawOnChartArea", false);
		}
	}

	private void applyTitleOptions(ObjectNode plugins) {
		if (setting == null) {
			return;
		}
		String title = safeText(setting.getLabel()).trim();
		if (!title.isEmpty()) {
			ObjectNode titleNode = plugins.putObject("title");
			titleNode.put("display", true);
			titleNode.put("text", title);
		}
	}

	private void applyNumberFormatOptions(ObjectNode options, Integer chartType, String pattern, ArrayNode datasets) {
		if (chartType != null && (chartType == 6 || chartType == 7 || chartType == 8)) {
			return;
		}
		// with two axes the left one shows the first dataset, so it takes that measure's pattern (like y1 below), not the
		// View's selected measure: else a count on the left got the amount's currency
		boolean twoAxes = options.path("scales").has("y1") && datasets != null && datasets.size() >= 2 && datasets.get(0) instanceof ObjectNode;
		if (twoAxes) {
			pattern = resolveMeasurePatternForLabel(((ObjectNode) datasets.get(0)).path("label").asText(""));
		}
		if (pattern != null && !pattern.isEmpty() && pattern.contains("€")) {
			ObjectNode scales = options.has("scales") && options.get("scales").isObject() ? (ObjectNode) options.get("scales") : options.putObject("scales");
			ObjectNode y = scales.has("y") && scales.get("y").isObject() ? (ObjectNode) scales.get("y") : scales.putObject("y");
			ObjectNode ticks = y.putObject("ticks");
			ObjectNode format = ticks.putObject("format");
			format.put("style", "currency");
			format.put("currency", "EUR");
		}
		// y1 axis resolves its own measure pattern independently from the second dataset
		ObjectNode scales = options.has("scales") && options.get("scales").isObject() ? (ObjectNode) options.get("scales") : null;
		if (scales != null && scales.has("y1") && scales.get("y1").isObject()) {
			String y1Pattern = null;
			if (datasets != null && datasets.size() >= 2 && datasets.get(1) instanceof ObjectNode) {
				String label = ((ObjectNode) datasets.get(1)).path("label").asText("");
				y1Pattern = resolveMeasurePatternForLabel(label);
			}
			if (y1Pattern != null && !y1Pattern.isEmpty() && y1Pattern.contains("€")) {
				ObjectNode y1 = (ObjectNode) scales.get("y1");
				ObjectNode ticks1 = y1.putObject("ticks");
				ObjectNode format1 = ticks1.putObject("format");
				format1.put("style", "currency");
				format1.put("currency", "EUR");
			}
		}
	}

	private String resolveMeasurePattern() {
		if (dataDetail == null) {
			return null;
		}
		List<DynamicDimension> measureDims = new ArrayList<>();
		if (dataDetail.getFilters() != null) {
			for (DynamicDimension dw : dataDetail.getFilters()) {
				if (dw.getManagedDimension().isMeasuresDimension()) {
					measureDims.add(dw);
				}
			}
		}
		if (dataDetail.getRows() != null) {
			for (DynamicDimension dw : dataDetail.getRows()) {
				if (dw.getManagedDimension().isMeasuresDimension()) {
					measureDims.add(dw);
				}
			}
		}
		if (dataDetail.getColumns() != null) {
			for (DynamicDimension dw : dataDetail.getColumns()) {
				if (dw.getManagedDimension().isMeasuresDimension()) {
					measureDims.add(dw);
				}
			}
		}

		for (DynamicDimension dw : measureDims) {
			String selected = dw.getSelectedFilterElementName();
			IElement ie = dw.getElementByName(selected);
			while (ie != null) {
				try {
					Object v = ie.getAttributeValue(DimensionMetadataUtil.ATT_MEASUREFORMAT);
					if (v != null) {
						String pattern = v.toString();
						if (!pattern.isEmpty()) {
							return pattern;
						}
					}
				} catch (Exception e) {
					// Ignore and continue with parent traversal.
				}
				if (ie.getParents() != null && ie.getParents().length > 0) {
					ie = ie.getParents()[0];
				} else {
					ie = null;
				}
			}
		}

		if (dataDetail.getView() != null) {
			return dataDetail.getView().getNumberFormat();
		}
		return null;
	}

	private String resolveMeasurePatternForLabel(String elementLabel) {
		if (dataDetail == null || elementLabel == null || elementLabel.isEmpty()) {
			return null;
		}
		List<DynamicDimension> measureDims = new ArrayList<>();
		if (dataDetail.getFilters() != null) {
			for (DynamicDimension dw : dataDetail.getFilters()) {
				if (dw.getManagedDimension().isMeasuresDimension()) {
					measureDims.add(dw);
				}
			}
		}
		if (dataDetail.getRows() != null) {
			for (DynamicDimension dw : dataDetail.getRows()) {
				if (dw.getManagedDimension().isMeasuresDimension()) {
					measureDims.add(dw);
				}
			}
		}
		if (dataDetail.getColumns() != null) {
			for (DynamicDimension dw : dataDetail.getColumns()) {
				if (dw.getManagedDimension().isMeasuresDimension()) {
					measureDims.add(dw);
				}
			}
		}
		for (DynamicDimension dw : measureDims) {
			IElement ie = dw.getElementByName(elementLabel);
			if (ie == null) { // a dynamic element whose label leaves out the marker (ElementLabel)
				ie = dw.getElementByName(DimensionMetadataUtil.DYNPREFIX + elementLabel);
			}
			if (ie == null) {
				ie = dw.getElementByName(DimensionMetadataUtil.SYNPREFIX + elementLabel);
			}
			while (ie != null) {
				try {
					Object v = ie.getAttributeValue(DimensionMetadataUtil.ATT_MEASUREFORMAT);
					if (v != null) {
						String p = v.toString();
						if (!p.isEmpty()) {
							return p;
						}
					}
				} catch (Exception e) {
					// Ignore and continue with parent traversal.
				}
				if (ie.getParents() != null && ie.getParents().length > 0) {
					ie = ie.getParents()[0];
				} else {
					ie = null;
				}
			}
		}
		return null;
	}

	private DateTimeFormatter resolveDateAxisFormatter() {
		Locale locale = resolveChartLocale();
		String pattern = resolveLocalizedDatePattern(locale);
		try {
			return DateTimeFormatter.ofPattern(pattern, locale);
		} catch (Exception e) {
			return DateTimeFormatter.ofPattern("dd.MM.yyyy", locale);
		}
	}

	private Locale resolveChartLocale() {
		if (setting != null && setting.getView() != null && setting.getView().getLocale() != null) {
			return setting.getView().getLocale();
		}
		return LocaleUtil.getInstance().getLocale();
	}

	private String resolveLocalizedDatePattern(Locale locale) {
		try {
			DateFormat dateFormat = DateFormat.getDateInstance(DateFormat.SHORT, locale);
			if (dateFormat instanceof SimpleDateFormat) {
				String pattern = ((SimpleDateFormat) dateFormat).toPattern().replaceAll("\\byy\\b", "yyyy");
				if (pattern != null && !pattern.isEmpty()) {
					return pattern;
				}
			}
		} catch (Exception e) {
			// ignore and use fallback pattern
		}
		return "dd.MM.yyyy";
	}

	private String withAlpha(String hex, double alpha) {
		if (hex == null || !hex.startsWith("#") || (hex.length() != 7 && hex.length() != 4)) {
			return hex;
		}
		int r;
		int g;
		int b;
		if (hex.length() == 7) {
			r = Integer.parseInt(hex.substring(1, 3), 16);
			g = Integer.parseInt(hex.substring(3, 5), 16);
			b = Integer.parseInt(hex.substring(5, 7), 16);
		} else {
			r = Integer.parseInt(hex.substring(1, 2) + hex.substring(1, 2), 16);
			g = Integer.parseInt(hex.substring(2, 3) + hex.substring(2, 3), 16);
			b = Integer.parseInt(hex.substring(3, 4) + hex.substring(3, 4), 16);
		}
		return "rgba(" + r + "," + g + "," + b + "," + alpha + ")";
	}

}
