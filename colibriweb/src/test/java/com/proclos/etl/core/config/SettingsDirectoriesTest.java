package com.proclos.etl.core.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The directories are set once at startup and then stay fixed; an earlier getInstance() must not prevent that (stage,
 * 2026-11-19: the data directory stayed unset for a whole run and every file connection failed).
 */
class SettingsDirectoriesTest {

	@TempDir
	Path tmp;

	private Object[] saved;

	@BeforeEach
	void save() {
		saved = Settings.directoriesForTest();
		Settings.resetDirectoriesForTest();
	}

	@AfterEach
	void restore() throws Exception {
		Settings.resetDirectoriesForTest();
		if ((Boolean) saved[3]) {
			Settings.initDirectories((String) saved[0], (String) saved[1], (String) saved[2]);
		}
	}

	private String dir(String name) throws Exception {
		File f = tmp.resolve(name).toFile();
		f.mkdirs();
		return f.getCanonicalPath();
	}

	@Test
	void earlyGetInstanceDoesNotBlockInitialisation() throws Exception {
		Settings settings = Settings.getInstance();
		assertThrows(IllegalStateException.class, settings::getDataDir);

		assertTrue(Settings.initDirectories(dir("root"), dir("data"), dir("config")));

		assertEquals(dir("data"), settings.getDataDir());
		assertEquals(dir("root"), Settings.getRootDir());
		assertEquals(dir("config"), Settings.getConfigDir());
	}

	@Test
	void secondInitialisationIsIgnored() throws Exception {
		Settings.initDirectories(dir("root"), dir("data"), null);

		assertFalse(Settings.initDirectories(dir("other-root"), dir("other-data"), dir("other-config")));

		assertEquals(dir("data"), Settings.getInstance().getDataDir());
		assertEquals(dir("root"), Settings.getRootDir());
		assertEquals(dir("root") + File.separator + "config", Settings.getConfigDir());
	}

	@Test
	void explicitChangeKeepsWhatIsNotGiven() throws Exception {
		Settings.initDirectories(dir("root"), dir("data"), dir("config"));

		Settings.changeDirectories(null, dir("new-data"), null, "test");

		assertEquals(dir("new-data"), Settings.getInstance().getDataDir());
		assertEquals(dir("root"), Settings.getRootDir());
		assertEquals(dir("config"), Settings.getConfigDir());
	}
}
