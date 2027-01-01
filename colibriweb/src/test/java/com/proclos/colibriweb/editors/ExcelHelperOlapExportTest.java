package com.proclos.colibriweb.editors;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.etl.HeaderColumn;
import com.proclos.colibriweb.olap.AttributePiece;
import com.proclos.colibriweb.olap.CellContent;
import com.proclos.colibriweb.olap.ElementInfo;
import com.proclos.colibriweb.olap.ElementWrapper;
import com.proclos.colibriweb.olap.OlapDataRow;
import com.proclos.colibriweb.olap.SyntheticAttribute;
import com.proclos.joc.IAttributeManager;
import com.proclos.joc.IAttribute;
import com.proclos.joc.IElement;

/**
 * The Excel export of a view whose row dimension shows a multi-column composite attribute: the follow-up rows (whose
 * coordinates the table leaves blank) repeat each column's own value, not the joined label of the attribute.
 */
class ExcelHelperOlapExportTest {

    /** A dimension whose attributes have the given values for every element. */
    private static IAttributeManager dimension(Map<String, String> values) {
        return (IAttributeManager) Proxy.newProxyInstance(ExcelHelperOlapExportTest.class.getClassLoader(), new Class<?>[] { IAttributeManager.class },
                (proxy, method, args) -> {
                    if (!method.getName().equals("getAttributeByName") || !values.containsKey(args[0])) {
                        return null;
                    }
                    String name = (String) args[0];
                    return Proxy.newProxyInstance(ExcelHelperOlapExportTest.class.getClassLoader(), new Class<?>[] { IAttribute.class },
                            (p, m, a) -> m.getName().equals("evaluate") ? values.get(name)
                                    : m.getName().equals("evaluateList") ? List.of(values.get(name)) : m.getName().equals("toString") ? name : null);
                });
    }

    private static IElement element(String name) {
        return (IElement) Proxy.newProxyInstance(ExcelHelperOlapExportTest.class.getClassLoader(), new Class<?>[] { IElement.class },
                (proxy, method, args) -> switch (method.getName()) {
                case "getName" -> name;
                case "getChildCount" -> 0;
                default -> null;
                });
    }

    /** Element name, Name and From (a date shown as dd.MM.yyyy), one column each. */
    private static SyntheticAttribute eventColumns() {
        AttributePiece from = new AttributePiece("From");
        from.setDateInputFormat("yyyy-MM-dd");
        from.setDateOutputFormat("dd.MM.yyyy");
        return new SyntheticAttribute(1L, "Event", List.of(new AttributePiece(null), new AttributePiece("Name"), from),
                dimension(Map.of("Name", "Concert", "From", "2026-05-01")), true, " - ");
    }

    private static OlapDataRow row(SyntheticAttribute attribute, boolean followUp, double value, LinkedHashMap<String, HeaderColumn> header) {
        ElementInfo info = new ElementInfo(new ElementWrapper(element("4711"), new String[0]), attribute, true, false, followUp, null);
        info.setExpandMultiColumn(true);
        OlapDataRow row = new OlapDataRow();
        row.setElementInfo(new ElementInfo[] { info });
        row.setRawValues(new ArrayList<>(List.of(new CellContent(value, new DecimalFormat("0.00"), null))));
        row.setHeader(header);
        return row;
    }

    private static LinkedHashMap<String, HeaderColumn> header(String... names) {
        LinkedHashMap<String, HeaderColumn> header = new LinkedHashMap<>();
        for (int i = 0; i < names.length; i++) {
            HeaderColumn column = new HeaderColumn();
            column.setId(i);
            column.setName(names[i]);
            header.put(names[i], column);
        }
        return header;
    }

    private static List<Object> cells(XSSFRow row) {
        List<Object> result = new ArrayList<>();
        for (int i = 0; i < row.getLastCellNum(); i++) {
            var cell = row.getCell(i);
            result.add(switch (cell.getCellType()) {
            case NUMERIC -> cell.getNumericCellValue();
            default -> cell.getStringCellValue();
            });
        }
        return result;
    }

    @Test
    void aFollowUpRowRepeatsEachColumnsOwnValue() throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            LinkedHashMap<String, HeaderColumn> header = header("Event", "Name", "From", "Brutto");
            SyntheticAttribute attribute = eventColumns();
            OlapDataRow first = row(attribute, false, 12.5, header);
            OlapDataRow followUp = row(attribute, true, 7.0, header);
            XSSFSheet sheet = wb.createSheet("View");
            new ExcelHelper(wb, "View").exportOlapData(sheet, List.of(first, followUp), 0, 0);

            assertEquals(List.of("4711", "Concert", "01.05.2026", 12.5), cells(sheet.getRow(0)));
            // before: every coordinate cell of the follow-up row held the joined label "4711 - Concert - 01.05.2026"
            assertEquals(List.of("4711", "Concert", "01.05.2026", 7.0), cells(sheet.getRow(1)));
        }
    }
}
