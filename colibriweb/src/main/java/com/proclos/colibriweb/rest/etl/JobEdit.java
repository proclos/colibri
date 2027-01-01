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
package com.proclos.colibriweb.rest.etl;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.jdom2.Element;
import org.jdom2.output.Format;
import org.jdom2.output.XMLOutputter;

import com.proclos.etl.core.util.XMLUtil;

/**
 * The step change of a job for the ETL MCP's edit_job: removes and adds executions in a job's {@code <executions>} and returns
 * the job's new XML, which the caller saves as save_component does. A step is written "type name", e.g. "load TurnoverCube" or
 * "job Turnover". Free of database calls.
 */
public final class JobEdit {

    private JobEdit() {
    }

    /** One step: an execution's type and the name of the component it runs. */
    record Step(String type, String name) {

        static Step parse(String text) {
            String t = text == null ? "" : text.trim();
            int space = t.indexOf(' ');
            if (space <= 0 || t.substring(space + 1).isBlank()) {
                throw new IllegalArgumentException("A step is written \"type name\", e.g. \"load SalesCube\" or \"job Dimensions\"; got \"" + t + "\"");
            }
            return new Step(t.substring(0, space).toLowerCase(Locale.ROOT), t.substring(space + 1).trim());
        }

        boolean matches(Element e) {
            return type.equals(e.getAttributeValue("type", "load")) && name.equals(e.getAttributeValue("nameref"));
        }

        @Override
        public String toString() {
            return type + " " + name;
        }
    }

    /**
     * The job's XML with the steps of {@code remove} taken out and those of {@code add} put in, in their order, after the step
     * {@code after} ("start": at the beginning; none: at the end).
     */
    public static String apply(String xml, List<String> add, String after, List<String> remove) {
        boolean adding = add != null && !add.isEmpty();
        boolean removing = remove != null && !remove.isEmpty();
        if (!adding && !removing) {
            throw new IllegalArgumentException("Nothing to change: give add, remove or both");
        }
        Element root;
        try {
            root = XMLUtil.stringTojdom(xml);
        } catch (Exception e) {
            throw new IllegalArgumentException("The job's XML can't be read: " + e.getMessage());
        }
        if (!root.getChildren("execution").isEmpty()) {
            throw new IllegalArgumentException("The job has its steps directly below <job> (the older form): rewrite it with <executions> "
                    + "by saving its XML");
        }
        Element executions = root.getChild("executions");
        if (executions == null) {
            executions = new Element("executions");
            root.addContent(executions);
        }
        if (removing) {
            for (String text : remove) {
                Step step = Step.parse(text);
                Element found = find(executions, step);
                if (found == null) {
                    throw new IllegalArgumentException("The job has no step " + step + "; its steps: " + steps(executions));
                }
                executions.removeContent(found);
            }
        }
        if (adding) {
            int index;
            if (after == null || after.isBlank()) {
                index = executions.getChildren("execution").size();
            } else if ("start".equalsIgnoreCase(after.trim())) {
                index = 0;
            } else {
                Step anchor = Step.parse(after);
                Element found = find(executions, anchor);
                if (found == null) {
                    throw new IllegalArgumentException("after: the job has no step " + anchor + "; its steps: " + steps(executions));
                }
                index = executions.getChildren("execution").indexOf(found) + 1;
            }
            List<Element> list = executions.getChildren("execution");
            for (String text : add) {
                Step step = Step.parse(text);
                if (find(executions, step) != null) {
                    throw new IllegalArgumentException("The job runs " + step + " already");
                }
                Element e = new Element("execution").setAttribute("type", step.type()).setAttribute("nameref", step.name());
                if (index >= list.size()) {
                    executions.addContent(e);
                } else {
                    executions.addContent(executions.indexOf(list.get(index)), e);
                }
                list = executions.getChildren("execution");
                index++;
            }
        }
        return new XMLOutputter(Format.getPrettyFormat().setOmitDeclaration(true).setIndent("  ")).outputString(root);
    }

    private static Element find(Element executions, Step step) {
        for (Element e : executions.getChildren("execution")) {
            if (step.matches(e)) {
                return e;
            }
        }
        return null;
    }

    private static String steps(Element executions) {
        List<String> names = new ArrayList<>();
        for (Element e : executions.getChildren("execution")) {
            names.add(e.getAttributeValue("type", "load") + " " + e.getAttributeValue("nameref"));
        }
        return names.isEmpty() ? "none" : String.join(", ", names);
    }
}
