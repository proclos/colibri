package com.proclos.etl.core.util;

import java.util.ArrayList;
import java.util.List;

import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;
import com.proclos.joc.IElement.ElementType;

/**
 * A plan dimension (type {@link DimensionMetadataUtil.DimensionTypes#PLAN}, OLAP planning). The element that holds the real
 * data (the <em>actual</em> element) is named in the dimension's metadata {@link DimensionMetadataUtil.MetaKeys#MASTER},
 * written by the dimension load (its option {@code master}, by default the dimension's first leaf). Every other leaf is a
 * plan variant; consolidations are read-only comparisons. A variant is open (writable by planners) unless its internal
 * attribute {@link DimensionMetadataUtil#ATT_PLANSTATE} is {@code locked}. Without a valid actual element nothing is a
 * variant, so a dimension whose metadata is incomplete is never written by users.
 */
public final class PlanDimension {

	public static final String OPEN = "open";
	public static final String LOCKED = "locked";

	private final IDimension dimension;
	private final String actualName;

	/** Reads the actual element's name from the dimension's metadata in {@code database}. */
	public PlanDimension(IDatabase database, IDimension dimension) {
		this(dimension, actualName(database, dimension));
	}

	/** With the actual element's name given (the dimension load, before it writes the metadata; tests). */
	public PlanDimension(IDimension dimension, String actualName) {
		this.dimension = dimension;
		this.actualName = actualName != null && !actualName.isBlank() ? actualName.trim() : null;
	}

	private static String actualName(IDatabase database, IDimension dimension) {
		if (database == null || dimension == null) {
			return null;
		}
		Object v = new DimensionMetadataUtil(database, dimension.getName()).getDimensionMetaValues().get(DimensionMetadataUtil.MetaKeys.MASTER.toString());
		return v != null ? v.toString() : null;
	}

	public IDimension getDimension() {
		return dimension;
	}

	/** The name the metadata gives for the actual element, or null. */
	public String getActualName() {
		return actualName;
	}

	/** The element of the real data, or null when the metadata names none or an element that isn't a leaf of the dimension. */
	public IElement getActual() {
		if (actualName == null) {
			return null;
		}
		IElement e = dimension.getElementByName(actualName);
		return e != null && e.getChildCount() == 0 ? e : null;
	}

	public boolean isActual(IElement element) {
		return element != null && actualName != null && actualName.equals(element.getName()) && element.getChildCount() == 0;
	}

	/** A leaf other than the actual element, provided the dimension has a valid actual element. */
	public boolean isVariant(IElement element) {
		return element != null && element.getChildCount() == 0 && !isActual(element) && getActual() != null;
	}

	/** A variant is open unless it is locked. */
	public boolean isOpen(IElement element) {
		return isVariant(element) && !LOCKED.equals(state(element));
	}

	private static String state(IElement element) {
		try {
			Object v = element.getAttributeValue(DimensionMetadataUtil.ATT_PLANSTATE);
			return v != null ? v.toString().trim().toLowerCase() : "";
		} catch (Exception e) {
			return ""; // the attribute isn't there (yet)
		}
	}

	public List<IElement> getVariants() {
		List<IElement> result = new ArrayList<>();
		if (getActual() != null) {
			for (IElement e : dimension.getElements()) {
				if (isVariant(e)) {
					result.add(e);
				}
			}
		}
		return result;
	}

	/** Sets a variant open or locked; the attribute is created when the dimension doesn't have it yet. */
	public void setOpen(IElement variant, boolean open) {
		if (!isVariant(variant)) {
			throw new IllegalArgumentException(variant.getName() + " is not a plan variant");
		}
		setState(dimension, variant, open);
	}

	/** Writes the state of any element (the dimension load locks the former actual element before it becomes a variant). */
	public static void setState(IDimension dimension, IElement element, boolean open) {
		if (dimension.getAttributeByName(DimensionMetadataUtil.ATT_PLANSTATE.getName()) == null) {
			dimension.addAttribute(DimensionMetadataUtil.ATT_PLANSTATE.getName(), ElementType.ELEMENT_STRING);
		}
		dimension.addAttributeValues(DimensionMetadataUtil.ATT_PLANSTATE, new IElement[] { element }, new Object[] { open ? OPEN : LOCKED });
	}

	/** The first leaf of the dimension in its order (the default actual element), or null. */
	public static IElement firstLeaf(IDimension dimension) {
		for (IElement e : dimension.getElements()) {
			if (e.getChildCount() == 0) {
				return e;
			}
		}
		return null;
	}
}
