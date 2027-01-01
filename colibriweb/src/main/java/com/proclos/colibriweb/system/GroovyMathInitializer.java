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

package com.proclos.colibriweb.system;

import org.codehaus.groovy.runtime.NullObject;

import groovy.lang.GroovySystem;

public class GroovyMathInitializer {

    public static void allowNullMathematics() {
        // Fetch the official system metaclass for all null instances in Groovy
        GroovySystem.getMetaClassRegistry().getMetaClass(NullObject.class);

        // Use an ExpandoMetaClass to dynamically inject math operators directly into null
        groovy.lang.ExpandoMetaClass emc = new groovy.lang.ExpandoMetaClass(NullObject.class, false, true);

        // 1. Define 'null + Number'
        emc.registerInstanceMethod("plus", new groovy.lang.Closure<Object>(null) {
            public Object doCall(Number right) {
                return right;
            }
        });

        // 2. Define 'null - Number'
        emc.registerInstanceMethod("minus", new groovy.lang.Closure<Object>(null) {
            public Object doCall(Number right) {
                if (right instanceof Double)
                    return -right.doubleValue();
                if (right instanceof java.math.BigDecimal)
                    return ((java.math.BigDecimal) right).negate();
                return -right.longValue();
            }
        });

        // 3. Define 'null * Number'
        emc.registerInstanceMethod("multiply", new groovy.lang.Closure<Object>(null) {
            public Object doCall(Number right) {
                if (right instanceof Double)
                    return 0.0;
                if (right instanceof java.math.BigDecimal)
                    return java.math.BigDecimal.ZERO;
                return 0;
            }
        });

        // 4. Define 'Number + null' (This fixes the left-hand side problem!)
        // We register this on Object/Number level to catch mixed-order operations safely
        GroovySystem.getMetaClassRegistry().getMetaClass(Number.class);
        groovy.lang.ExpandoMetaClass nmc = new groovy.lang.ExpandoMetaClass(Number.class, false, true);
        nmc.registerInstanceMethod("plus", new groovy.lang.Closure<Object>(null) {
            public Object doCall(NullObject right) {
                // 'this' refers to the left-hand side Number instance
                return getDelegate();
            }
        });

        // Initialize and apply the modifications globally
        emc.initialize();
        nmc.initialize();
        GroovySystem.getMetaClassRegistry().setMetaClass(NullObject.class, emc);
        GroovySystem.getMetaClassRegistry().setMetaClass(Number.class, nmc);
    }
}