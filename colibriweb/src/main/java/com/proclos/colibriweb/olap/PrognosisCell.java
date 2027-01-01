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

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import com.proclos.etl.core.util.Errors;

import java.text.DecimalFormat;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.proclos.colibriweb.olap.OlapUtil.AggregateCell;
import com.proclos.joc.ICell;

/**
 * The forecast of a Time Comparison element in mode PROGNOSIS for the target element (TimeCompareElement.doPrognosis):
 * its total so far, extended by {@link PickupForecast} from the comparison elements added as history, limited by the
 * bounds. Marked {@code prognosis} with the method, range and accuracy as title, or {@code prognosis-none} with the
 * total so far when there is too little history.
 */
public class PrognosisCell extends OverlayCell {

	private static final Logger log = LogManager.getLogger(PrognosisCell.class);

	public class DateFilter {
		private LocalDate virtualToday;
		private int dimPos;
		/** The date a time element's name stands for (the dimension's calendar). */
		private java.util.function.Function<String, java.util.Optional<LocalDate>> dateOf;

		public DateFilter() {
		}

		public DateFilter(LocalDate virtualToday, int dimPos, java.util.function.Function<String, java.util.Optional<LocalDate>> dateOf) {
			this.virtualToday = virtualToday;
			this.dimPos = dimPos;
			this.dateOf = dateOf;
		}

		protected boolean filterVirtToday(ICell actualCell) {
			if (isFiltering() && actualCell != null) {
				try {
					String dateString = actualCell.getPathNameAt(dimPos);
					LocalDate cellDate = dateOf.apply(dateString.toString()).orElse(null);
					if (cellDate == null) {
						log.debug("Prognosis cell not filtered: no date for " + dateString);
						return true; // a name that is no date of the calendar counts, as an unparsable one always did
					}
					return cellDate.isBefore(virtualToday);
				} catch (Exception e) {
					log.debug("Prognosis cell not filtered: " + Errors.describe(e));
				}
			}
			return true;
		}

		public boolean isFiltering() {
			return virtualToday != null;
		}
	}

	private static final String FORMAT = "#,##0.##";

	private ICell actual;
	/** the comparison elements by element id (several may end on the same day) */
	private Map<Integer, PrognosisCell> history = new LinkedHashMap<>();
	private Double value;
	private Integer upperThreshold;
	private Integer lowerThreshold;
	private DateFilter filter = new DateFilter();

	public PrognosisCell(ICell cell, Integer upperThreshold, Integer lowerThreshold) {
		super(cell, CellsUtil.getNumericValue(cell.getValue()));
		this.upperThreshold = upperThreshold;
		this.lowerThreshold = lowerThreshold;
	}

	public ICell getActual() {
		return actual;
	}

	public void setActual(ICell actual) {
		this.actual = actual;
	}

	public void addHistoryCell(int referenceId, PrognosisCell cell) {
		history.put(referenceId, cell);
	}

	/** With a fixed today: only the cells of time elements before it count (their dates from {@code dateOf}). */
	public void filter(LocalDate virtToday, int dimPos, java.util.function.Function<String, java.util.Optional<LocalDate>> dateOf) {
		filter = new DateFilter(virtToday, dimPos, dateOf);
	}

	/** The target's total so far; with a fixed today only the days before it. */
	private Double getBaseValue() {
		if (filter.isFiltering() && getBaseCell() instanceof AggregateCell baseCell) {
			return baseCell.getCellList().stream().filter(c -> filter.filterVirtToday(c)).map(c -> CellsUtil.getNumericValue(c.getValue())).mapToDouble(Double::doubleValue).sum();
		}
		return CellsUtil.getNumericValue(getBaseCell().getValue());
	}

	@Override
	public Double getValue() {
		if (value == null) {
			double soFar = getBaseValue();
			List<PickupForecast.Observation> observations = new ArrayList<>(history.size());
			Double maxFull = null;
			Double minFull = null;
			for (PrognosisCell c : history.values()) {
				double reference = CellsUtil.getNumericValue(c.getActual() != null ? c.getActual().getValue() : null);
				double full = CellsUtil.getNumericValue(c.getBaseCell().getValue());
				maxFull = (maxFull == null ? full : Math.max(maxFull, full));
				minFull = (minFull == null ? full : Math.min(minFull, full));
				observations.add(new PickupForecast.Observation(reference, full));
			}
			PickupForecast.Result result = PickupForecast.forecast(soFar, observations);
			if (result == null) {
				value = soFar;
				setMarkup(new CellMarkup("prognosis-none",
						"No forecast: " + observations.size() + " finished comparison element(s), at least 2 are needed. Shown: the total so far."));
			} else {
				value = bound(result.value(), maxFull, minFull);
				DecimalFormat f = new DecimalFormat(FORMAT);
				String title = "Forecast " + f.format(value) + " (" + (result.method() == PickupForecast.Method.MULTIPLICATIVE ? "multiplicative" : "additive")
						+ " pickup), so far " + f.format(soFar) + ", range " + f.format(bound(result.low(), maxFull, minFull)) + " to "
						+ f.format(bound(result.high(), maxFull, minFull)) + ", " + result.comparisons() + " comparison elements"
						+ (result.meanError() != null ? ", mean error " + new DecimalFormat("0.#").format(result.meanError() * 100) + " %" : "")
						+ (result.alternative() != null ? "; " + (result.method() == PickupForecast.Method.MULTIPLICATIVE ? "additive" : "multiplicative") + " pickup: "
								+ f.format(bound(result.alternative(), maxFull, minFull)) : "");
				setMarkup(new CellMarkup("prognosis", title));
			}
		}
		return value;
	}

	/** The bounds in percent of the largest and the smallest final of the comparison elements. */
	private double bound(double v, Double maxFull, Double minFull) {
		if (upperThreshold != null && maxFull != null) {
			v = Math.min(v, maxFull * upperThreshold / 100.0);
		}
		if (lowerThreshold != null && minFull != null) {
			v = Math.max(v, minFull * lowerThreshold / 100.0);
		}
		return v;
	}

}
