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

package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import com.proclos.colibriweb.system.PageThemes;
import com.proclos.etl.core.node.tree.ITreeElement;
import com.proclos.etl.core.node.tree.ITreeManager;
import com.proclos.etl.core.node.tree.TreeManager;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

/** Date placeholders in the name of a dynamic time element. */
class ElementLabelTest {

    private static final LocalDate START = LocalDate.of(2026, 1, 1);
    private static final LocalDate END = LocalDate.of(2026, 10, 12);

    @Test
    void startAndEndAreFilledIn() {
        assertEquals("*Aktuelles Jahr bis 12.10. (Vortag)", ElementLabel.resolve("*Aktuelles Jahr bis {end:dd.MM.} (Vortag)", START, END, Locale.GERMANY));
        assertEquals("01.01.2026 – 12.10.2026", ElementLabel.resolve("{start} – {end}", START, END, Locale.GERMANY), "default pattern");
        assertEquals("seit 1. Jänner", ElementLabel.resolve("seit {start:d. MMMM}", START, END, Locale.forLanguageTag("de-AT")));
    }

    @Test
    void aNameWithoutPlaceholderStaysAsItIs() {
        assertFalse(ElementLabel.hasPlaceholder("Aktuelles Jahr"));
        assertFalse(ElementLabel.hasPlaceholder("Menge {Stück}"), "braces alone are no placeholder");
        assertEquals("Menge {Stück}", ElementLabel.resolve("Menge {Stück}", START, END, Locale.GERMANY));
        assertTrue(ElementLabel.hasPlaceholder("bis {end}"));
    }

    @Test
    void theLabelStoredOnATreeElementIsShownInPlaceOfItsName() throws Exception {
        // as DynamicForrest and OlapTimeUtil do it: the tree knows the attribute, the time element gets its label
        ITreeManager manager = new TreeManager("*bis {end:dd.MM.}", new AtomicLong(1));
        manager.addAttribute(DimensionMetadataUtil.ATT_LABEL.getName(), ElementType.ELEMENT_STRING);
        ITreeElement element = manager.addBaseElement("*bis {end:dd.MM.}", ElementType.ELEMENT_DYNAMIC_TIME);
        ITreeElement plain = manager.addBaseElement("*ohne {end} Label", ElementType.ELEMENT_DYNAMIC_TIME);
        manager.addAttributeValues(DimensionMetadataUtil.ATT_LABEL, new IElement[] { manager.getElementByName(element.getName()) },
                new Object[] { ElementLabel.resolve(element.getName(), START, END, Locale.GERMANY) });

        IElement stored = manager.getElementByName("*bis {end:dd.MM.}");
        assertEquals("*bis {end:dd.MM.}", stored.getName(), "the name is what views and filters refer to");
        assertEquals("*bis 12.10.", ElementLabel.of(stored));
        assertEquals("*bis 12.10.", new ElementWrapper(stored, new String[] {}).toString(null));
        assertEquals("*ohne {end} Label", ElementLabel.of(manager.getElementByName(plain.getName())), "no label stored: the name");
    }

    @Test
    void whatCannotBeFilledInStaysAsWritten() {
        assertEquals("bis {end:HH:mm}", ElementLabel.resolve("bis {end:HH:mm}", START, END, Locale.GERMANY), "a date has no time");
        assertEquals("bis {end}", ElementLabel.resolve("bis {end}", START, null, Locale.GERMANY), "no date known");
    }

    @Test
    void theMarkerOfADynamicElementCanBeLeftOut() {
        assertTrue(ElementLabel.isMarked("*Kartenanzahl"));
        assertTrue(ElementLabel.isMarked(DimensionMetadataUtil.SYNPREFIX + "Anzahl"));
        assertFalse(ElementLabel.isMarked("Anzahl"));
        assertEquals("Kartenanzahl", ElementLabel.unmarked("*Kartenanzahl"));
        assertEquals("Anzahl", ElementLabel.unmarked(DimensionMetadataUtil.SYNPREFIX + "Anzahl"));
        assertEquals("Events*Reihen", ElementLabel.unmarked("*Events*Reihen")); // only the leading marker
        assertEquals("Brutto", ElementLabel.unmarked("Brutto"));
    }

    @Test
    void aWorkerThreadTakesTheMarkerRuleOfItsPage() throws Exception {
        ITreeManager manager = new TreeManager("*Kartenanzahl", new AtomicLong(1));
        IElement element = manager.getElementByName(manager.addBaseElement("*Kartenanzahl", ElementType.ELEMENT_DYNAMIC_TIME).getName());
        assertEquals("*Kartenanzahl", ElementLabel.of(element), "no page: the name as it is");
        assertEquals("Kartenanzahl", PageThemes.withHiddenDynamicMarker(true, () -> ElementLabel.of(element)));
        assertEquals("*Kartenanzahl", PageThemes.withHiddenDynamicMarker(false, () -> ElementLabel.of(element)));
        assertEquals("*Kartenanzahl", ElementLabel.of(element), "handed over only for the work");
    }
}
