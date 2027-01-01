package com.proclos.colibriweb.system;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Which request paths are page fragments, answered 404 by {@link FragmentAccessFilter}. */
class FragmentAccessFilterTest {

	@Test
	void pagesPass() {
		for (String page : new String[] { "/index.xhtml", "/error.xhtml", "/viewExpired.xhtml", "/ETL/admin/admin.xhtml", "/ETL/project/list.xhtml",
				"/KJUB/dashboard/report.xhtml", "/KJUB/view/edit.xhtml", "/PAD/company/list.xhtml", "/PORTAL/home/home.xhtml",
				"/PORTAL/profile/profile.xhtml", "/system/resolvecomponent.xhtml", "/system/unauthorized.xhtml" }) {
			assertFalse(FragmentAccessFilter.isFragment(page), page);
		}
	}

	@Test
	void fragmentsAreRefusedAtAnyDepthAndWithEitherExtension() {
		for (String fragment : new String[] { "/ETL/admin/elements/olapEditor.xhtml", "/ETL/admin/elements/olapEditor.jsf",
				"/ETL/execution/elements/activeExecutions.xhtml", "/ETL/connection/elements/settingsEditor/content.xhtml", "/ETL/panels/dataPreview.xhtml",
				"/PORTAL/common/menu.xhtml", "/common/favoriteList.xhtml", "/layout/template_NoColumns.xhtml",
				"/resources/templates/common/defaultPage/defaultPage.xhtml", "/KJUB/view/ELEMENTS/viewTable.XHTML",
				"/KJUB/view/elements/viewTable.xhtml;jsessionid=abc", "//ETL//panels//logPanel.xhtml" }) {
			assertTrue(FragmentAccessFilter.isFragment(fragment), fragment);
		}
	}

	@Test
	void staticFilesAndOtherServletsPass() {
		for (String other : new String[] { "/resources/design/logo.svg", "/css/default/default.css", "/jakarta.faces.resource/components.js", "/jakarta.faces.resource/common/menu.js.xhtml",
				"/jakarta.faces.resource/default.css.xhtml",
				"/api/olap/status", "/docs/common/page.html", null }) {
			assertFalse(FragmentAccessFilter.isFragment(other), String.valueOf(other));
		}
	}
}
