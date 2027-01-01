/*
 * Copyright (C) 2008-2016 Jedox AG
 * Developed by proclos OG, Wien, on behalf of Jedox AG. Intellectual property rights: proclos OG, Wien.
 *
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

package com.proclos.etl.components.transform;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.rosuda.JRI.RMainLoopCallbacks;
import org.rosuda.JRI.Rengine;

import java.io.StringWriter;

/**
 * REngineManager Handles the access to the Rconsole and the REngine Only one instance of R is allowed to run in one JVM, hence you can run new Rengine() only once in the JVM. This
 * is a design limitation of R which does not allow multiple threads.
 */

public class REngineManager {

	static public class RConsole implements RMainLoopCallbacks {

		private boolean outputEnabled = false;
		private StringWriter writer = new StringWriter();
		private boolean hasError = false;

		public RConsole() {
		}

		public void setOutputEnabled(boolean outputEnabled) {
			this.outputEnabled = outputEnabled;
		}

		@Override
		public void rBusy(Rengine re, int which) {
			log.debug("rBusy(" + which + ")");
		}

		@Override
		public String rChooseFile(Rengine arg0, int arg1) {
			return null;
		}

		@Override
		public void rFlushConsole(Rengine arg0) {

		}

		@Override
		public void rLoadHistory(Rengine arg0, String arg1) {
		}

		@Override
		public String rReadConsole(Rengine re, String prompt, int addToHistory) {
			return null;
		}

		@Override
		public void rSaveHistory(Rengine arg0, String arg1) {

		}

		@Override
		public void rShowMessage(Rengine re, String message) {
			log.info("rShowMessage \"" + message + "\"");

		}

		@Override
		public void rWriteConsole(Rengine re, String text, int oType) {
			if (oType == 1) {
				hasError = true;
				writer.append(text);
			} else {
				if (outputEnabled && !hasError)
					writer.append(text);
			}
		}

		public StringWriter getWriter() {
			return writer;
		}

		public boolean hasError() {
			return hasError;
		}

		public void reset() {
			hasError = false;
			// clear all console messages
			writer = new StringWriter();
		}
	}

	private static REngineManager instance = null;
	private Rengine re;
	private RConsole console;
	private boolean isLocked = false;
	private static final Logger log = LogManager.getLogger(REngineManager.class);

	private REngineManager() {
	}

	/**
	 * gets the singleton instance of this ConfigManager
	 * 
	 * @return the productive instance
	 */
	public synchronized static final REngineManager getInstance() throws RuntimeException {
		if (instance == null) {
			instance = new REngineManager();
			instance.console = new RConsole();
			String[] args = new String[1];
			args[0] = "--no-save";
			instance.re = new Rengine(args, false, instance.console);
			log.info("R Engine created, waiting for R");
			// the engine creates R is a new thread, so we should wait until it's ready
			if (!instance.re.waitForR()) {
				throw new RuntimeException("Cannot load R");
			}
		}
		if (instance.isLocked) {
			log.info("R Engine currently locked, waiting...");
		}
		while (instance.isLocked) {
			try {
				Thread.sleep(1);
			} catch (InterruptedException e) {
				throw new RuntimeException(e.getMessage());
			}
		}
		instance.setLocked(true);
		log.debug("R Engine locked");
		return instance;
	}

	public synchronized void setLocked(boolean lock) {
		isLocked = lock;
	}

	public static final void releaseInstance() {
		// Release the lock on the Rengine
		instance.setLocked(false);
		log.debug("R Engine unlocked");
	}

	public Rengine getRengine() {
		return re;
	}

	public RConsole getConsole() {
		return console;
	}

	/* ToDo: Check if necessary and if yes find a good place of calling it */

}
