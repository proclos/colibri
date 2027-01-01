/*
 * Copyright (C) 2008-2016 Jedox AG
 *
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

package com.proclos.etl.components.extract;

import com.proclos.etl.core.util.Errors;

import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.poi.openxml4j.exceptions.InvalidFormatException;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.ss.usermodel.BuiltinFormats;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.RichTextString;
import org.apache.poi.xssf.eventusermodel.ReadOnlySharedStringsTable;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.apache.poi.xssf.model.StylesTable;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFRichTextString;
import org.xml.sax.Attributes;
import org.xml.sax.ContentHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

import com.proclos.etl.components.extract.ExcelExtract.Range;
import com.proclos.etl.core.component.ComponentRuntimeException;
import com.proclos.etl.core.util.XMLUtil;

public class ExcelSheetParser {

    private static final Logger log = LogManager.getLogger(ExcelSheetParser.class);

    enum xssfDataType {
        BOOL, ERROR, FORMULA, INLINESTR, SSTINDEX, NUMBER,
    }

    int countrows = 0;
    static final String stopParsing = "STOP";

    /** A number other than a small whole one: kept as the file writes it, so that a text column shows no rounding and no exponent. */
    record NumberText(String text) {
        @Override
        public String toString() {
            return text;
        }
    }

    private static Object number(String n) {
        try {
            return Integer.valueOf(n);
        } catch (NumberFormatException e) {
            try {
                Double.parseDouble(n);
                return new NumberText(n);
            } catch (NumberFormatException noNumber) {
                return n;
            }
        }
    }

    private class XSSFSheetHandler extends DefaultHandler {

        private StylesTable stylesTable;
        private ReadOnlySharedStringsTable sharedStringsTable;

        // Set when V start element is seen
        private boolean vIsOpen;
        // Set inside the phonetic reading of a text (Japanese): not part of its value
        private boolean inPhonetic;

        // Set when cell start element is seen;
        // used when cell close element is seen.
        private xssfDataType nextDataType;

        // Used to format numeric cell values.
        private short formatIndex;
        private String formatString;

        private int thisColumn = 0;
        // The last column printed to the output stream
        private int lastColumnNumber = 0;

        // Gathers characters as they are seen.
        private StringBuffer value;

        private int thisRow = 0;
        private boolean useRow = true;
        private ArrayList<Object> row = new ArrayList<Object>();

        public XSSFSheetHandler(StylesTable styles, ReadOnlySharedStringsTable strings) {
            this.stylesTable = styles;
            this.sharedStringsTable = strings;
            this.value = new StringBuffer();
            this.nextDataType = xssfDataType.NUMBER;
            row = new ArrayList<Object>();
        }

        @Override
        public void startElement(String uri, String localName, String name, Attributes attributes) throws SAXException {

            if ("row".equals(name)) {
                // thisRow++;
                // if (thisRow==1) {
                // Handle empty rows in Excel file
                try {
                    thisRow = Integer.parseInt(attributes.getValue("r"));
                } catch (NumberFormatException e) {
                    log.debug("Could not parse row index in Excel file");
                    thisRow++;
                }
                thisColumn = 0;
                useRow = (range.getMinRow() <= thisRow && thisRow <= range.getMaxRow());
            }
            if (!useRow) {
                return;
            }
            if ("v".equals(name)) {
                vIsOpen = true;
                // Clear contents cache
                value.setLength(0);
            } else if ("is".equals(name)) { // a text in the cell itself: one or, where it is formatted, several t
                value.setLength(0);
            } else if ("rPh".equals(name)) {
                inPhonetic = true;
            } else if ("t".equals(name) && this.nextDataType.equals(xssfDataType.INLINESTR)) {
                vIsOpen = !inPhonetic;
            }
            // c => cell
            else if ("c".equals(name) && useRow) {
                // Get the cell reference
                String r = attributes.getValue("r");
                // Get the column index
                thisColumn = r != null ? range.getColumnIndex(r) : thisColumn + 1; // the reference is optional

                // Set up defaults.
                this.nextDataType = xssfDataType.NUMBER;
                this.formatIndex = -1;
                this.formatString = null;
                String cellType = attributes.getValue("t");
                String cellStyleStr = attributes.getValue("s");
                if ("b".equals(cellType)) {
                    nextDataType = xssfDataType.BOOL;
                } else if ("e".equals(cellType)) {
                    nextDataType = xssfDataType.ERROR;
                } else if ("inlineStr".equals(cellType)) {
                    nextDataType = xssfDataType.INLINESTR;
                } else if ("s".equals(cellType)) {
                    nextDataType = xssfDataType.SSTINDEX;
                } else if ("str".equals(cellType)) {
                    nextDataType = xssfDataType.FORMULA;
                } else if (cellStyleStr != null) {
                    // It's a number, but almost certainly one
                    // with a special style or format
                    int styleIndex = Integer.parseInt(cellStyleStr);
                    XSSFCellStyle style = stylesTable.getStyleAt(styleIndex);
                    this.formatIndex = style.getDataFormat();
                    this.formatString = style.getDataFormatString();
                    if (this.formatString == null) {
                        this.formatString = BuiltinFormats.getBuiltinFormat(this.formatIndex);
                    }
                }
            }

        }

        @Override
        @SuppressWarnings("unchecked")
        public void endElement(String uri, String localName, String name) throws SAXException {

            if (!useRow) {
                return;
            }
            Object thisObject = null;
            if ("rPh".equals(name)) {
                inPhonetic = false;
            } else if ("v".equals(name) || "t".equals(name)) {
                vIsOpen = false;
            }

            // v => contents of a cell
            /*
             * added the t variant because of such cases mantis 21641 <row outlineLevel="0" r="1"> <c r="A1" s="0" t="inlineStr"> <is> <t>KstStelle</t> </is> </c> </row>
             */
            if (("v".equals(name) || "is".equals(name)) && range.isIncludedColumn(thisColumn)) {
                // Process the value contents as required.
                // Do now, as characters() may be called more than once
                switch (nextDataType) {

                case BOOL:
                    thisObject = value.toString().startsWith("0") ? "FALSE" : "TRUE";
                    break;

                case ERROR:
                    thisObject = "ERROR:" + value.toString();
                    break;

                case FORMULA:
                    thisObject = value.toString();
                    break;

                case INLINESTR:
                    // TODO: have seen an example of this, so it's untested.
                    XSSFRichTextString rtsi = new XSSFRichTextString(value.toString());
                    thisObject = rtsi.toString();
                    break;

                case SSTINDEX:
                    String sstIndex = value.toString();
                    try {
                        int idx = Integer.parseInt(sstIndex);
                        RichTextString rtss = sharedStringsTable.getItemAt(idx);
                        thisObject = rtss.toString();
                    } catch (NumberFormatException ex) {
                        throw new SAXException("The sheet names a shared text that isn't one: " + sstIndex, ex);
                    }
                    break;

                case NUMBER:
                    String n = value.toString();
                    if (n.isBlank()) {
                        break;
                    }
                    if (this.formatString != null && DateUtil.isADateFormat(this.formatIndex, this.formatString)) {
                        // by the number itself: a text with a two-digit year put birth dates into the wrong century
                        thisObject = DateUtil.getJavaDate(Double.parseDouble(n), date1904, null, true);
                        if (sdf != null) {
                            thisObject = sdf.format(thisObject);
                        }
                    } else {
                        thisObject = number(n);
                    }
                    break;

                default:
                    log.error("Unexpected Excel cell type:" + nextDataType);
                    break;
                }

                // empty columns for missing fields in row
                for (int i = lastColumnNumber + 1; i < thisColumn; ++i) {
                    if (range.isIncludedColumn(i)) {
                        row.add(null);
                    }
                }
                if (range.isIncludedColumn(thisColumn)) {
                    row.add(thisObject);
                }

                if (thisColumn > 0) {
                    lastColumnNumber = thisColumn;
                }

            } else if ("row".equals(name)) {
                // We're onto a new row
                data.add((ArrayList<Object>) row.clone());
                row = new ArrayList<Object>();
                lastColumnNumber = 0;

                if (thisRow >= range.getMaxRow()) {
                    throw new SAXException(stopParsing);
                }

            }
        }

        /**
         * Captures characters only if a suitable element is open. Originally was just "v"; extended for inlineStr also.
         */
        @Override
        public void characters(char[] ch, int start, int length) throws SAXException {
            if (vIsOpen) {
                value.append(ch, start, length);
            }
        }

    }

    private OPCPackage xlsxPackage;
    private Range range;
    private SimpleDateFormat sdf = null;
    private boolean date1904; // the workbook counts its days from 1904 (old Excel for Mac)
    private ArrayList<ArrayList<Object>> data;

    public ExcelSheetParser(OPCPackage pkg, Range range, SimpleDateFormat sdf) {
        this.xlsxPackage = pkg;
        this.range = range;
        this.sdf = sdf;
    }

    /**
     * Parses and shows the content of one sheet using the specified styles and shared-strings tables.
     */
    private void processSheet(StylesTable styles, ReadOnlySharedStringsTable strings, InputStream sheetInputStream)
            throws IOException, ParserConfigurationException, SAXException, ComponentRuntimeException {

        log.info("Parsing Excel worksheet " + range.getSheetName());
        InputSource sheetSource = new InputSource(sheetInputStream);
        SAXParserFactory saxFactory = XMLUtil.getSAXFactory();
        saxFactory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); // a workbook has none; its entities could read files
        SAXParser saxParser = saxFactory.newSAXParser();
        XMLReader sheetParser = saxParser.getXMLReader();
        ContentHandler handler = new XSSFSheetHandler(styles, strings);
        sheetParser.setContentHandler(handler);
        try {
            sheetParser.parse(sheetSource);
        } catch (SAXException e) {
            if (!stopParsing.equals(e.getMessage())) {
                throw new ComponentRuntimeException(Errors.describe(e), e);
            }
        }
    }

    private static boolean isDate1904(XSSFReader reader) throws Exception {
        boolean[] result = new boolean[1];
        SAXParserFactory factory = XMLUtil.getSAXFactory();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        try (InputStream workbook = reader.getWorkbookData()) {
            factory.newSAXParser().parse(workbook, new DefaultHandler() {
                @Override
                public void startElement(String uri, String localName, String name, Attributes attributes) {
                    if (name.equals("workbookPr") || name.endsWith(":workbookPr")) {
                        String value = attributes.getValue("date1904");
                        result[0] = "1".equals(value) || "true".equals(value);
                    }
                }
            });
        }
        return result[0];
    }

    private InputStream getSheetStream(XSSFReader xssfReader) throws ComponentRuntimeException, InvalidFormatException, IOException {
        XSSFReader.SheetIterator iter = (XSSFReader.SheetIterator) xssfReader.getSheetsData();
        if (range.getSheetName() == null) {
            // take first sheet
            InputStream stream = iter.next();
            range.setSheetName(iter.getSheetName()); // Sheet name only required for logging
            return stream;
        } else {
            while (iter.hasNext()) {
                InputStream stream = iter.next();
                if (range.getSheetName().equals(iter.getSheetName())) {
                    return stream;
                }
            }
            throw new ComponentRuntimeException("Sheet with name " + range.getSheetName() + " not found");
        }
    }

    public ArrayList<String> getWorkSheets() throws ComponentRuntimeException {
        try {
            ArrayList<String> sheets = new ArrayList<String>();
            XSSFReader xssfReader = new XSSFReader(this.xlsxPackage);
            XSSFReader.SheetIterator iter = (XSSFReader.SheetIterator) xssfReader.getSheetsData();
            while (iter.hasNext()) {
                iter.next();
                sheets.add(iter.getSheetName());
            }
            return sheets;
        } catch (Exception e) {
            throw new ComponentRuntimeException("Error in parsing Excel sheet: " + Errors.describe(e), e);
        }

    }

    /**
     * Starts the parsing of the XLSx workbook file
     * 
     */
    public void process() throws ComponentRuntimeException {

        data = new ArrayList<ArrayList<Object>>();
        InputStream stream = null;
        try {
            ReadOnlySharedStringsTable strings = new ReadOnlySharedStringsTable(this.xlsxPackage);
            XSSFReader xssfReader = new XSSFReader(this.xlsxPackage);
            StylesTable styles = xssfReader.getStylesTable();
            date1904 = isDate1904(xssfReader);
            stream = getSheetStream(xssfReader);
            processSheet(styles, strings, stream);

        } catch (Exception e) {
            throw new ComponentRuntimeException("Error in parsing Excel sheet: " + Errors.describe(e), e);
        } finally {
            if (stream != null) {
                try {
                    stream.close();
                } catch (IOException e) {
                    // the sheet is read, or its own error is on the way
                }
            }
        }
    }

    public ArrayList<ArrayList<Object>> getData() {
        return data;
    };

}
