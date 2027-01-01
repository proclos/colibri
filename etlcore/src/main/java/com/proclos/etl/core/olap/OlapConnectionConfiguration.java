package com.proclos.etl.core.olap;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.logging.log4j.LogManager;

import com.proclos.etl.core.config.Settings;
import com.proclos.joc.JocDriverManager;
import com.proclos.joc.core.ConnectionConfiguration;

/**
 * colibri's OLAP connection configuration: a {@link ConnectionConfiguration} whose type, unless the caller sets one, is
 * the application default ({@link #applicationDefault()}).
 */
public class OlapConnectionConfiguration extends ConnectionConfiguration {

	/** Name of the application property that {@link #applicationDefault()} reads. */
	public static final String DEFAULT_PROPERTY = "colibri.olap.connectionType";

	private final Map<String, String> driverProperties = new LinkedHashMap<>();

	public OlapConnectionConfiguration() {
		setConnectionType(applicationDefault());
	}

	/**
	 * A setting the connection's driver gets as a property beside the configuration's own fields (the Palo driver's
	 * {@code acceptGzip}, {@code reuseSockets}); null removes it.
	 */
	public void setDriverProperty(String name, String value) {
		if (value == null) {
			driverProperties.remove(name);
		} else {
			driverProperties.put(name, value);
		}
	}

	/** The settings of {@link #setDriverProperty}, unmodifiable. */
	public Map<String, String> getDriverProperties() {
		return Map.copyOf(driverProperties);
	}

	/**
	 * The backend used by every connection that does not set its own type: the value of the application property
	 * {@value #DEFAULT_PROPERTY} ({@code palo}, its former name {@code legacy}, {@code flux} or {@code flux-http},
	 * case-insensitive). Unset, blank or not a valid value (with a warning): the embedded engine ({@code flux}) when its
	 * driver is there and licensed, else a fluxolap server ({@code flux-http}, at {@code colibri.olap.host}/{@code port}),
	 * so that an installation without the embedded engine needs no setting. The removed {@code both}, which read from Palo,
	 * falls back to {@link ConnectionType#PALO} with a warning. It also decides the global default connection
	 * ({@code ConnectionManager.getConnection(null)}), which has no type of its own. A connection that does set its type
	 * (an OLAP connection's {@code connectionType}) always wins.
	 */
	public static ConnectionType applicationDefault() {
		String value = Settings.getInstance().getSetting(DEFAULT_PROPERTY, null);
		if (value == null || value.isBlank()) {
			return fluxDefault();
		}
		try {
			return ConnectionType.parse(value);
		} catch (IllegalArgumentException e) {
			boolean both = ConnectionType.REMOVED_BOTH.equalsIgnoreCase(value.trim());
			ConnectionType fallback = both ? ConnectionType.PALO : fluxDefault();
			LogManager.getLogger(OlapConnectionConfiguration.class).warn("Invalid value '" + value + "' of " + DEFAULT_PROPERTY
					+ " (expected palo, flux or flux-http) -- using " + fallback.name().toLowerCase().replace('_', '-') + "."
					+ (both ? " " + ConnectionType.BOTH_REMOVED : ""));
			return fallback;
		}
	}

	/**
	 * The embedded engine if its driver is there and may be used (its licence, {@link ConnectionManager#embeddedUsable()}),
	 * else a fluxolap server.
	 */
	static ConnectionType fluxDefault() {
		return ConnectionManager.getInstance().embeddedUsable() ? ConnectionType.FLUX : ConnectionType.FLUX_HTTP;
	}
}
