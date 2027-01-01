package com.proclos.colibriweb.rest.olap.dto;

import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One widget of a dashboard (a ChartViewSetting): what the widget properties in the dashboard editor show. GET lists them;
 * PATCH changes the fields it gives (omitted or null: unchanged, "" clears a text). What the editor wires up with side
 * effects is read only here: the widget type SELECTION/PDF and its selection, a change to or from a table.
 */
@Schema(name = "OlapDashboardWidget", description = "A dashboard widget's properties, as the dashboard editor's widget properties.")
@JsonInclude(JsonInclude.Include.NON_NULL)
public class WidgetPayload {

    @Schema(description = "The widget's id.", readOnly = true)
    public Long id;

    @Schema(description = "The widget's version: give it back on PATCH (or as If-Match) to be refused with 409 when it changed meanwhile.")
    public Integer version;

    @Schema(description = "The dashboard's version after the call (every change raises it). On POST: the version read (GET "
            + "/api/olap/dashboards/{id}), 409 when the dashboard changed meanwhile.")
    public Integer dashboardVersion;

    @Schema(description = "The dashboard View the widget draws (its data: GET /api/olap/views/{viewId}).", readOnly = true)
    public Long viewId;

    @Schema(description = "That View's name.", readOnly = true)
    public String viewName;

    @Schema(description = "The widget's place among the View's widgets, left to right (PUT /api/olap/dashboards/{id}/order changes it).", readOnly = true)
    public Integer sortOrder;

    @Schema(description = "Tables: NORMAL, SELECTION (its selected rows filter the other widgets: every non-selection widget, and the SELECTION widgets after it) or PDF (a report per row). A "
            + "SELECTION or PDF widget is a table and its View's only widget.")
    public String widgetType;

    @Schema(description = "SELECTION tables: 0 none, 1 single, 2 multiple.")
    public Integer selectionMode;

    @Schema(description = "SELECTION tables: rows selected at the start, 0..99.")
    public Integer preselect;

    @Schema(description = "SELECTION tables with multiple selection: how the selected elements are combined: SUM, AVG, STD, MAX or MIN; "
            + "\"\" = none.")
    public String aggregate;

    @Schema(description = "PDF tables: the report, the attribute of the rows' dimension that locates each row's file.")
    public String pdfAttribute;

    @Schema(description = "PDF tables: the attribute naming the file; \"\" = the default.")
    public String pdfNameAttribute;

    @Schema(description = "The heading. A designer's \" \" is a widget without a caption line; \"\" clears it.")
    public String title;

    @Schema(description = "Chart type: -1 table, 0 bars, 1 bars acc, 2 lines, 3 lines acc, 6 pie, 7 ring, 8 polar area, 9 kpi, "
            + "10 event list, 11 ranking. A View has at most one table (400 otherwise); a chart is a NORMAL widget.")
    public Integer type;

    @Schema(description = "A heading inside a chart.")
    public String label;

    public String description;

    @Schema(description = "Text when the widget has nothing to show (a chart, list or table without data); \"\" = the theme's text.")
    public String noDataTitle;

    @Schema(description = "A second line below noDataTitle; optional.")
    public String noDataText;

    @Schema(description = "The reader may switch between the top and the bottom rows (\"Top n / Bottom n\"); needs a rowCount.")
    public Boolean orderSwitch;

    @Schema(description = "With orderSwitch: the title while the bottom rows are shown; \"\" = the title.")
    public String bottomTitle;

    @Schema(description = "With orderSwitch: the description while the bottom rows are shown; \"\" = the description.")
    public String bottomDescription;

    public Boolean active;

    @Schema(description = "Pixels; 0 = automatic.")
    public Integer width;

    @Schema(description = "Pixels; 0 = automatic.")
    public Integer height;

    @Schema(description = "Rows shown; 0 = all. Charts that sum their rows show the rest as one slice.")
    public Integer rowCount;

    @Schema(description = "Charts: the one value column shown (1 = first), 0 = all; event list: the progress column; ranking: the value "
            + "column; kpi: 2 = value/comparison pairs.")
    public Integer columnCount;

    @Schema(description = "Readers see the widget only from this many View rows on; 0 = always.")
    public Integer minRows;

    public Integer rowLevel;

    public Integer columnLevel;

    @Schema(description = "Charts: a legend up to this many series.")
    public Integer showLegend;

    @Schema(description = "Charts: values below this percentage are combined into one slice; 0..100.")
    public Integer compression;

    @Schema(description = "Pie, ring, polar area: charts side by side; kpi: cards per line (0 = all in one line).")
    public Integer circularColumns;

    public Boolean swapAxes;

    public Boolean swapData;

    public Boolean multiAxis;

    @Schema(description = "Bars and lines: a running total.")
    public Boolean aggregateValues;

    public Boolean fillArea;

    @Schema(description = "kpi: a card below zero is not shown.")
    public Boolean hideNegative;

    @Schema(description = "Tables: the columns' least width in pixels.")
    public Integer minWidthCol;

    @Schema(description = "Tables: the row label columns' greatest width in pixels.")
    public Integer maxWidthCol;

    @Schema(description = "Tables: font size in pixels.")
    public Integer fontSize;

    public Boolean sortable;

    public Boolean searchable;

    public Boolean drillable;

    @Schema(description = "Tables: \"\" (Colibri) or \"powerbi\".")
    public String style;
}
