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

import java.io.Serializable;

import org.jboss.logging.Logger;
import org.omnifaces.cdi.Param;

import com.proclos.colibriweb.entity.etl.UserFile;
import com.proclos.colibriweb.system.UserSession;

import io.quarkus.security.UnauthorizedException;
import jakarta.enterprise.context.RequestScoped;
import jakarta.faces.context.FacesContext;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.transaction.Transactional;

@Named("userFileExport")
@RequestScoped
public class UserFileExport implements Serializable {

	/**
	 * 
	 */
	private static final long serialVersionUID = 2245218141101706985L;

	@Inject
	FacesContext facesContext;

	@Inject
	UserSession userProvider;

	@Param
	private Long fileId;

	@Inject
	private EntityManager entityManager;

	@Inject
	private Logger log;

	@Transactional
	public String download() {
		String defaultCharSet = "UTF-8";
		String defaultMimeType = "application/xml";
		HttpServletResponse response = (HttpServletResponse) facesContext.getExternalContext().getResponse();
		try {
			UserFile file = entityManager.find(UserFile.class, fileId);
			if (file != null && file.getCreator().equals(userProvider.getCurrentUser())) {
				byte[] bytes = file.getData();
				defaultMimeType += "; charset=" + defaultCharSet;
				response.setContentType(defaultMimeType);
				response.addHeader("Content-disposition", "attachment; filename=\"" + file.getFileName().replaceAll("[^\\x00-\\x7F]", "") + "\"");
				ServletOutputStream os = response.getOutputStream();
				os.write(bytes);
				os.flush();
				os.close();
			} else {
				throw new UnauthorizedException("File access denied.");
			}
			facesContext.responseComplete();
		} catch (Exception e) {
			log.error("Failed to export file " + fileId + ": " + e.getMessage(), e);
		}

		return null;
	}
}