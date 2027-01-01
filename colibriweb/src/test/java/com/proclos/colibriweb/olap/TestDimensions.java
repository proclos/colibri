package com.proclos.colibriweb.olap;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.concurrent.atomic.AtomicLong;

import com.proclos.colibriweb.entity.olap.ManagedDimension;
import com.proclos.etl.core.util.DimensionMetadataUtil.DimensionTypes;
import com.proclos.joc.IDatabase;
import com.proclos.joc.IDimension;
import com.proclos.joc.IElement;

/** View dimensions over a test database for tests outside this package (the constructor is package-private). */
public final class TestDimensions {

	private TestDimensions() {
	}

	/** A plain View dimension without an OLAP dimension behind it, for tests that only need a row or column axis. */
	public static DynamicDimension plain(String name) {
		ManagedDimension md = new ManagedDimension() {
			private static final long serialVersionUID = 1L;

			@Override
			public DimensionTypes getDimensionType() {
				return DimensionTypes.NORMAL;
			}
		};
		md.setName(name);
		return new DynamicDimension(md, null, null);
	}

	/** A View dimension over {@code dim} with these elements selected, in this order. */
	public static DynamicDimension selecting(IDatabase db, IDimension dim, String... selected) {
		ManagedDimension md = new ManagedDimension() {
			private static final long serialVersionUID = 1L;

			@Override
			public DimensionTypes getDimensionType() {
				return DimensionTypes.NORMAL;
			}
		};
		md.setName(dim.getName());
		DynamicDimension d = new DynamicDimension(md, dim, db);
		d.setDynamicForrest(new DynamicForrest(dim, new AtomicLong(Integer.MIN_VALUE / 2), new ElementSelectionHandler()), false);
		for (String name : selected) {
			IElement e = d.getElementByName(name);
			assertNotNull(e, name);
			d.getSelectionHandler().getSelectedElementObjects().add(new ElementWrapper(e, new String[0]));
		}
		return d;
	}
}
