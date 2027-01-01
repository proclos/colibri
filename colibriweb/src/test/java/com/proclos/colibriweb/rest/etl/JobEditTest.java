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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

/** edit_job's step change: add in order after a step, at the start or the end; remove; refusals name the job's steps. */
class JobEditTest {

    private static final String JOB = """
            <job name="default" type="Standard">
              <comment>the default job</comment>
              <executions>
                <execution type="job" nameref="Dimensions" />
                <execution type="job" nameref="Salaries" />
              </executions>
            </job>""";

    private static String steps(String xml) {
        return JobCheck.JobInfo.parse("default", "Standard", xml).steps().stream().map(s -> s.kind() + " " + s.name()).collect(Collectors.joining(", "));
    }

    @Test
    void addsAtTheEndByDefault() {
        String xml = JobEdit.apply(JOB, List.of("job Turnover"), null, null);
        assertEquals("job Dimensions, job Salaries, job Turnover", steps(xml));
        assertTrue(xml.contains("<comment>the default job</comment>"), xml);
    }

    @Test
    void addsInOrderAfterAStepOrAtTheStart() {
        assertEquals("job Dimensions, load A, load B, job Salaries", steps(JobEdit.apply(JOB, List.of("load A", "load B"), "job Dimensions", null)));
        assertEquals("load A, job Dimensions, job Salaries", steps(JobEdit.apply(JOB, List.of("load A"), "start", null)));
    }

    @Test
    void removesAndAddsInOneChange() {
        assertEquals("job Dimensions, job Turnover", steps(JobEdit.apply(JOB, List.of("job Turnover"), null, List.of("job Salaries"))));
    }

    @Test
    void namesWithSpacesAndAJobWithoutExecutions() {
        String xml = JobEdit.apply("<job name=\"x\" type=\"Standard\"/>", List.of("load Sales Cube"), null, null);
        assertEquals("load Sales Cube", steps(xml));
    }

    @Test
    void refusals() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> JobEdit.apply(JOB, null, null, List.of("load Nope")));
        assertTrue(e.getMessage().contains("job Dimensions, job Salaries"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> JobEdit.apply(JOB, List.of("job Salaries"), null, null), "runs it already");
        assertThrows(IllegalArgumentException.class, () -> JobEdit.apply(JOB, List.of("Turnover"), null, null), "no type");
        assertThrows(IllegalArgumentException.class, () -> JobEdit.apply(JOB, List.of("job X"), "job Nope", null), "unknown after");
        assertThrows(IllegalArgumentException.class, () -> JobEdit.apply(JOB, List.of(), null, List.of()), "nothing to change");
        assertThrows(IllegalArgumentException.class,
                () -> JobEdit.apply("<job name=\"o\"><execution type=\"load\" nameref=\"A\"/></job>", List.of("load B"), null, null), "older form");
    }
}
