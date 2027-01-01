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

package com.proclos.colibriweb.modules.etl;

import com.proclos.etl.core.util.Errors;

import java.nio.file.Files;
import java.nio.file.Path;
import com.proclos.colibriweb.system.Security;
import com.proclos.colibriweb.util.DataFiles;
import java.io.Serializable;

import org.jboss.logging.Logger;
import org.omnifaces.cdi.Param;


import jakarta.enterprise.context.RequestScoped;
import jakarta.faces.context.FacesContext;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletResponse;

@Named("globalFileExport")
@RequestScoped
public class GlobalFileExport implements Serializable {

	/**
	 * 
	 */
	private static final long serialVersionUID = 2245218141101706985L;

	@Inject
	FacesContext facesContext;

	@Param
	private String fileName;

	@Inject
	private Logger log;

	public String download() {
		String defaultCharSet = "UTF-8";
		String defaultMimeType = "application/xml";
		HttpServletResponse response = (HttpServletResponse) facesContext.getExternalContext().getResponse();
		try {
			Security.instance().checkRestriction(Security.MANAGE);
			Path file = DataFiles.resolve(fileName); // the name comes with the request
			if (Files.isRegularFile(file)) {
				byte[] bytes = Files.readAllBytes(file);
				defaultMimeType += "; charset=" + defaultCharSet;
				response.setContentType(defaultMimeType);
				response.addHeader("Content-disposition", "attachment; filename=\"" + file.getFileName().toString().replace("\"", "") + "\"");
				ServletOutputStream os = response.getOutputStream();
				os.write(bytes);
				os.flush();
				os.close();
			}
			facesContext.responseComplete();
		} catch (Exception e) {
			log.error("Failed to export file " + fileName + ": " + Errors.describe(e), Errors.internal(e));
		}

		return null;
	}
}