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

package com.proclos.colibriweb.entity;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface UIDisplay {

	public String display() default "";

	public String sort() default "";

	public int pos() default 0;

	public String area() default "center";

	public String format() default "yyyy-MM-dd";

	public boolean link() default false;

	public boolean visible() default true;

	public String type() default "default";

	public String styleClass() default "";

	public boolean searchable() default false;

	public String searchField() default "";

	/**
	 * The list of additional sortValues if sorting is
	 * module-dependend
	 *
	 * additionalSortValues = {moduleName + ";" + sortValue}
	 *
	 */
	String[] additionalSortValues() default "";

	String[] alternateDisplay() default "";

	String style() default "";

	String width() default "";

	/** A scope (its name, e.g. {@code portal}) the column belongs to: where it is not enabled, the column doesn't exist. Empty: always. */
	String scope() default "";
}
