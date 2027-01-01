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

import com.proclos.etl.core.util.Errors;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigProvider;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jdom2.Element;

import com.proclos.colibriweb.ITaskHolder;
import com.proclos.colibriweb.entity.admin.FetchInterval;
import com.proclos.colibriweb.entity.admin.GlobalVariable;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentHistory;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Job;
import com.proclos.colibriweb.entity.etl.Project;
import com.proclos.colibriweb.entity.olap.CellFormat;
import com.proclos.colibriweb.entity.user.ColibriRole;
import com.proclos.colibriweb.entity.user.ColibriUser;
import com.proclos.colibriweb.entity.user.RolePermission;
import com.proclos.colibriweb.etl.location.ColibriFileManagerProvider;
import com.proclos.colibriweb.etl.location.S3FileProvider;
import com.proclos.colibriweb.etl.location.SFTPFileProvider;
import com.proclos.colibriweb.etl.persistence.ColibriPersistenceSelector;
import com.proclos.colibriweb.modules.etl.VariableModule;
import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.service.HttpSessionManager;
import com.proclos.colibriweb.system.config.ColibriScope;
import com.proclos.colibriweb.system.config.ScopeProvider;
import com.proclos.colibriweb.util.ViewFormats;
import com.proclos.etl.components.scriptapi.OlapAPI;
import com.proclos.etl.core.component.ComponentFactory;
import com.proclos.etl.core.component.ConfigurationException;
import com.proclos.etl.core.component.ITypes;
import com.proclos.etl.core.component.Locator;
import com.proclos.etl.core.config.ConfigManager;
import com.proclos.etl.core.config.ISettingsProvider;
import com.proclos.etl.core.config.Settings;
import com.proclos.etl.core.config.auth.Authenticator;
import com.proclos.etl.core.connection.IConnection.FileLocation;
import com.proclos.etl.core.connection.IRelationalConnection;
import com.proclos.etl.core.connection.InternalConnectionManager;
import com.proclos.etl.core.execution.Execution;
import com.proclos.etl.core.execution.ExecutionState;
import com.proclos.etl.core.execution.Executor;
import com.proclos.etl.core.execution.ResultCodes;
import com.proclos.etl.core.execution.StateManager;
import com.proclos.etl.core.execution.StreamManager;
import com.proclos.etl.core.file.FileLocationManager;
import com.proclos.etl.core.persistence.DatastoreManager;
import com.proclos.etl.core.persistence.PersistenceSelection;
import com.proclos.etl.core.scriptapi.ScriptManager;
import com.proclos.etl.core.util.FileUtil;
import com.proclos.etl.core.util.MailUtil;
import com.proclos.etl.core.olap.ConnectionManager;

import io.opentelemetry.api.trace.Tracer;
import io.quarkus.arc.Arc;
import io.quarkus.arc.InstanceHandle;
import io.quarkus.arc.Unremovable;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.FlushModeType;
import jakarta.servlet.ServletContext;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionSynchronizationRegistry;
import jakarta.transaction.Transactional;

@Unremovable
@ApplicationScoped
@Named
public class TaskController {

	public static final String JOB = "job";
	public static final String SERVICE = "service";

	public enum Codes {
		OK, ERROR
	}

	protected static Logger log = LogManager.getLogger(TaskController.class);

	protected static DocumentBuilderFactory docBuilderfactory = DocumentBuilderFactory.newInstance();

	private ITaskHolder taskHolder;

	@Inject
	private ScheduledExecutorService executorService;

	@Inject
	TransactionSynchronizationRegistry transactions;

	@Inject
	private ColibriStateManager stateManager;

	@Inject
	private ColibriStoreManager storeManager;

	@Inject
	private ColibriStreamManager streamManager;

	@Inject
	ColibriMailBridge mailBridge;

	@Inject
	private ColibriFileManagerProvider fileManagerProvider;

	@Inject
	private ColibriETLAuthenticator etlAuthenticator;

	@Inject
	private CleanupRunner cleanupRunner;

	@Inject
	private JobRunner jobRunner;

	@Inject
	private Tracer tracer;

	// false: scheduled jobs and services are not started (an instance on a copy of another installation's database)
	@ConfigProperty(name = "colibri.etl.cron.enabled", defaultValue = "true")
	Boolean cronEnabled;
	private Boolean mailEnabled = Boolean.TRUE;

	private String version;
	private String versionDate;
	@ConfigProperty(name = "colibri.locale.country", defaultValue = "AT")
	private String country;
	@ConfigProperty(name = "colibri.locale.language", defaultValue = "de")
	private String language;
	@ConfigProperty(name = "colibri.etl.datadir", defaultValue = "WEB-INF/data/files")
	private String etlDataDir;
	@ConfigProperty(name = "colibri.etl.configdir", defaultValue = "WEB-INF/config")
	private String etlConfigDir;
	@ConfigProperty(name = "colibri.olap.preloadDelay", defaultValue = "60")
	private Integer preloadDelay;

	private Integer treeNodeMaxRows = 10;

	private String paloShared;
	private Integer maxComponentVersions;
	private Map<Long, ScheduledFuture<?>> futures = new HashMap<>();

	@Inject
	private ScopeProvider scopeProvider;

	public static TaskController instance() {
		InstanceHandle<TaskController> beanHandle = Arc.container().instance(TaskController.class);
		if (beanHandle.isAvailable()) {
			TaskController instance = beanHandle.get();
			return instance;
		} else {
			throw new RuntimeException("No Taskcontroller available");
		}
	}

	public Boolean getCronEnabled() {
		return cronEnabled;
	}

	public Boolean getMailEnabled() {
		return mailEnabled;
	}

	public EntityManager getTaskEntityManager() {
		EntityManagerFactory taskEMF = null;
		EntityManager manager = null;
		while (taskEMF == null) {
			taskEMF = getTaskEntityManagerFactory();
			if (taskEMF != null) {
				manager = taskEMF.createEntityManager();
				manager.setFlushMode(FlushModeType.COMMIT);
			} else {
				throw new RuntimeException("Unable to get Task-Entity Manager");
			}
		}
		return manager;
	}

	protected EntityManagerFactory getTaskEntityManagerFactory() {
		InstanceHandle<EntityManagerFactory> beanHandle = Arc.container().instance(EntityManagerFactory.class);
		if (beanHandle.isAvailable()) {
			EntityManagerFactory instance = beanHandle.get();
			return instance;
		} else {
			throw new RuntimeException("No EntityManagerFactory available");
		}
	}

	public ITaskHolder getTaskHolder() {
		return taskHolder;
	}

	void onStop(@Observes ShutdownEvent ev) {
		executorService.shutdownNow();
		// Releases the embedded fluxolap connector's native handle (and saves
		// any dirty legacy/flux databases) before this application context goes
		// away. Without this, a Quarkus dev-mode live-reload -- which fires
		// this same ShutdownEvent before recreating the CDI container -- leaks
		// the old native handle's memory every time: ConnectionManager's
		// fluxConnection is a JVM-process singleton with no other teardown path,
		// so the next open() just allocates a brand new native handle on top of
		// the still-live old one.
		com.proclos.etl.core.olap.ConnectionManager.getInstance().shutdown();
		try {
			executorService.awaitTermination(3, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt(); // shutting down anyway; the caller's thread keeps the interrupt
		}
	}

	private void ensureRole(String role, String scope, int accessLevel, EntityManager manager) {
		if (!StringUtils.isAllBlank(role)) {
			List<ColibriRole> colibriRole = manager.createQuery("from ColibriRole where name = :name", ColibriRole.class).setParameter("name", role)
					.getResultList();
			ColibriRole r = null;
			if (colibriRole.isEmpty()) {
				r = new ColibriRole();
				r.setName(role);
				r.setAccessLevel(accessLevel);
				// in the task transaction, as its permissions below (Panache's ColibriRole.persist used another
				// persistence context: the permissions then referenced a role that was never written)
				manager.persist(r);
			} else {
				r = colibriRole.get(0);
			}
			r.setScope(scope);
			List<RolePermission> permissions = manager.createQuery("from RolePermission where owner.id = :id", RolePermission.class)
					.setParameter("id", r.getId()).getResultList();
			if (permissions.isEmpty()) {
				switch (accessLevel) {
				case 0:
					manager.persist(new RolePermission(r, Security.ADMIN));
				case 1:
					manager.persist(new RolePermission(r, Security.MANAGE));
				case 2:
					manager.persist(new RolePermission(r, Security.EDIT));
				case 3:
					manager.persist(new RolePermission(r, Security.VIEW));
				}
			}
		}
	}

	@Transactional
	public void ensureAvailableRoles(EntityManager manager) {
		try {
			if (scopeProvider.getAvailableScopes().isEmpty()) {
				log.error("No scopes read yet: the scopes' roles cannot be ensured");
			}
			for (ColibriScope scope : scopeProvider.getAvailableScopes()) {
				ensureRole(scope.getAdminRole(), scope.getName(), 0, manager);
				ensureRole(scope.getCustomerAdminRole(), scope.getName(), 1, manager);
				ensureRole(scope.getUserRole(), scope.getName(), 2, manager);
				ensureRole(scope.getGuestRole(), scope.getName(), 3, manager);
			}
		} catch (Exception e) {
			log.warn("Roles not ensured: " + Errors.describe(e), e);
		}
	}

	private void checkDBInit() {
		EntityManager manager = null;
		try {
			manager = getTaskEntityManager();
			manager.getTransaction().begin();
			List<ColibriUser> users = manager.createQuery("from ColibriUser", ColibriUser.class).getResultList();
			if (users.isEmpty()) { // we have to initialize a new database to be able to access the system
				ColibriUser user = new ColibriUser();
				user.setAdminUser(true);
				user.setUsername("admin");
				user.setLastname("admin");
				manager.persist(user);
				FetchInterval interval = new FetchInterval();
				interval.setName("0 0 0 * * ?");
				interval.setLabel("Täglich");
				manager.persist(interval);
				interval = new FetchInterval();
				interval.setName("0 0 0 * * SUN");
				interval.setLabel("Wöchentlich");
				manager.persist(interval);
				interval = new FetchInterval();
				interval.setName("0 0 0 1 * ?");
				interval.setLabel("Monatlich");
				manager.persist(interval);
				interval = new FetchInterval();
				interval.setName("0 0 * * * ?");
				interval.setLabel("Stündlich");
				manager.persist(interval);
				interval = new FetchInterval();
				interval.setName("0 */5 * * * ?");
				interval.setLabel("Alle 05 Minuten");
				manager.persist(interval);
				interval = new FetchInterval();
				interval.setName("0 */30 * * * ?");
				interval.setLabel("Alle 30 Minuten");
				manager.persist(interval);
				interval = new FetchInterval();
				interval.setName("0 0 0-23/12 * * ?");
				interval.setLabel("Alle 12 Stunden");
				manager.persist(interval);
				interval = new FetchInterval();
				interval.setName("0 0 0-23/3 * * ?");
				interval.setLabel("Alle 3 Stunden");
				manager.persist(interval);
				interval = new FetchInterval();
				interval.setName("0 0 0-23/6 * * ?");
				interval.setLabel("Alle 6 Stunden");
				manager.persist(interval);
				interval = new FetchInterval();
				interval.setName("0 */1 * * * ?");
				interval.setLabel("Jede Minute");
				manager.persist(interval);
			}
			ensureAvailableRoles(manager);
			manager.flush();
		} catch (Exception e) {
			log.warn("Database initialisation failed: " + Errors.describe(e), e);
		} finally {
			if (manager != null) {
				try {
					manager.getTransaction().commit();
				} catch (Exception e) {
					log.warn("Start-up transaction not committed: " + Errors.describe(e), e);
				}
				manager.close();
			}
		}
	}

	void onStart(@Observes StartupEvent ev, ServletContext context) {
		initETLCoreSettings(context);
		ComponentFactory.getInstance(); // a registry that can't be read stops the start, before anything is written
		if (getCountry() != null) {
			LocaleUtil.setDefaultCountry(getCountry());
		}
		if (getLanguage() != null) {
			LocaleUtil.setDefaultLanguage(getLanguage());
		}
		Properties versionProperties = new Properties();
		try (InputStream versionStream = TaskController.class.getClassLoader().getResourceAsStream("META-INF/resources/WEB-INF/config/git.properties")) {
			if (versionStream != null) {
				versionProperties.load(versionStream);
				version = versionProperties.getProperty("git.commit.id.abbrev");
				versionDate = versionProperties.getProperty("git.commit.time");
			}
		} catch (Exception e) {
			log.warn("Cannot load git version info: " + Errors.describe(e), Errors.internal(e));
		}
		if (getMaxComponentVersions() != null) {
			ComponentHistory.MAX_VERSIONS = getMaxComponentVersions();
		}
		// check if we have a new db
		checkDBInit();
		// fill config manager if necessary
		EntityManager manager = null;
		try {
			manager = getTaskEntityManager();
			runSystemMigrations(manager);
			EnumCheckConstraints.drop(manager); // the schema update's enum checks block new enum values
			manager.getTransaction().begin();
			List<Project> projects = manager.createQuery("from Project project where project.active = true", Project.class).getResultList();
			for (Project p : projects) {
				try {
					Locator l = new Locator().add(p.getName());
					Element config = ConfigManager.getInstance().get(l);
					if (config == null || !config.getName().equals("project")) {
						Element xml = p.getETLXML();
						if (xml == null) {
							log.error("XML is null for project " + p.getName());
						}
						ConfigManager.getInstance().add(l, xml);
					}

				} catch (Exception e) {
					log.error("Error importing project " + p.getName() + ": " + Errors.describe(e), Errors.internal(e));
				}
			}
			// executions still queued, running or being stopped belong to the server that stopped: Invalid, with a reason and the last
			// time they were written as their end (listeners such as Live run until a rollout stops the server)
			int updated = manager.createQuery("update ExecutionInfo set status = :status, firstErrorMessage = coalesce(firstErrorMessage, :reason),"
					+ " stopDate = coalesce(stopDate, modificationDate) where status in (:statusList)")
					.setParameter("status", ResultCodes.Codes.statusInvalid)
					.setParameter("reason", "Ended by a server stop while it was running (status set at the next start).")
					.setParameter("statusList", Arrays.asList(ResultCodes.Codes.statusQueued, ResultCodes.Codes.statusRunning, ResultCodes.Codes.statusStopping,
							ResultCodes.Codes.statusInterrupting)) // the last two: the server was gone before their end was stored
					.executeUpdate();
			if (updated > 0) {
				log.info("Cleaned " + updated + " stale execution states.");
			}
			executorService.scheduleAtFixedRate(() -> cleanupRunner.run(), 20000, 86400000, TimeUnit.MILLISECONDS);
			if (Boolean.TRUE.equals(getCronEnabled())) {
				// scheduled
				List<Job> taskHolders = manager.createQuery("from Job j where j.interval is not null and j.isManual = false and j.isService=false", Job.class)
						.getResultList();
				for (Component c : taskHolders) {
					if (c instanceof ITaskHolder) {
						ITaskHolder h = (ITaskHolder) c;
						FetchInterval v = h.getInterval();
						String expression = v.getName();
						Locator l = new Locator().add(c.getProject().getName()).add(ITypes.Jobs).add(c.getName());
						ColibriUser user = manager.createQuery("from ColibriUser u where u.adminUser=true", ColibriUser.class).getSingleResult();
						invokeExecution(expression, c.getId(), l.toString(), user, JobDescriptor.JOB); // schedule for run
					}
				}
				// services; a manual one only by hand (it then reschedules itself until stopped, JobRunner)
				taskHolders = manager.createQuery("from Job j where j.isService = true and (j.isManual = false or j.isManual is null)", Job.class).getResultList();
				for (Component c : taskHolders) {
					if (c instanceof ITaskHolder) {
						Locator locator = new Locator().add(c.getProject().getName()).add(ITypes.Jobs).add(c.getName());
						ColibriUser user = manager.createQuery("from ColibriUser u where u.adminUser=true", ColibriUser.class).getSingleResult();
						Long componentId = c.getId();
						String locatorString = locator.toString();
						// delay service start to allow full system initialization
						executorService.schedule(() -> invokeExecution(null, componentId, locatorString, user, JobDescriptor.SERVICE), 5, TimeUnit.MINUTES);
					}
				}
			}
			// check autorun jobs
			Optional<String> autoRunJob = ConfigProvider.getConfig().getOptionalValue("colibri.etl.autorun", String.class);
			if (autoRunJob.isPresent()) {
				try {
					Locator locator = Locator.parse(autoRunJob.get());
					Component component = manager
							.createQuery("from Component c where c.name = :name and c.projectName = :projectName and c.dType = :dType", Component.class)
							.setParameter("name", locator.getName()).setParameter("projectName", locator.getRootName())
							.setParameter("dType", ComponentTypes.getComponentType(locator.getManager())).getSingleResult();
					ColibriUser user = manager.createQuery("from ColibriUser u where u.adminUser=true", ColibriUser.class).getSingleResult();
					Execution e = Executor.getInstance().createExecution(locator, VariableModule.getVariableAsProperties(manager.createQuery("from GlobalVariable", GlobalVariable.class).getResultList()), null, user.getUsername());
					Executor.getInstance().addExecution(e);
					invokeExecution(component.getId(), e.getKey(), true, user).get();
					boolean autoExit = Boolean.parseBoolean(ConfigProvider.getConfig().getValue("colibri.etl.autorunexit", String.class));
					if (autoExit) {
						System.exit(0);
					}
				} catch (Exception e) {
					log.error("Failed to run startup job " + autoRunJob + ": " + Errors.describe(e), Errors.internal(e));
				}
			}
			// handle custom view formats
			try {
				List<CellFormat> customFormats = manager.createQuery("from CellFormat f where f.active = true", CellFormat.class).getResultList();
				for (CellFormat cf : customFormats) {
					ViewFormats.getInstance().addCustomFormat(cf);
				}
			} catch (Exception e) {
				log.warn("Custom number formats not loaded: " + Errors.describe(e), e);
			}
		} catch (Exception e) {
			log.error("Start-up initialisation failed: " + Errors.describe(e), e);
		} finally {
			if (manager != null) {
				try {
					manager.getTransaction().commit();
				} catch (Exception e) {
					log.warn("Start-up transaction not committed: " + Errors.describe(e), e);
				}
				manager.close();
			}
		}
		registerFont(context);
		// check async preload of databases
		executorService.schedule(() -> {
			try {
				ConnectionManager.getInstance().getConnection(null).checkPreload(0);
			} catch (Exception e) {
				log.error("Failed to preload databases: " + Errors.describe(e), Errors.internal(e));
			}
			try {
				ConnectionManager.getInstance().checkFluxPreload(0);
			} catch (Exception e) {
				log.error("Failed to preload embedded fluxolap connector: " + Errors.describe(e), Errors.internal(e));
			}
		}, preloadDelay, TimeUnit.SECONDS);
		log.info("Startup done.");
	}

	private void registerFont(ServletContext context) {
		try (InputStream is = TaskController.class.getClassLoader()
				.getResourceAsStream("META-INF/resources/resources/design/fonts/Roboto/Roboto-Regular.ttf")) {
			if (is == null) {
				log.warn("Custom font resource not found in packaged application.");
				return;
			}
			java.awt.Font base = java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, is);
			java.awt.GraphicsEnvironment ge = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment();
			ge.registerFont(base);
		} catch (Exception e) {
			log.error("Failed to register custom font: " + Errors.describe(e), Errors.internal(e));
		}
	}

	private boolean dbExists(Connection connection, String dbname) throws Exception {
		String checkCommand = "select exists(SELECT datname FROM pg_catalog.pg_database WHERE datname = ?)";
		try (PreparedStatement st = connection.prepareStatement(checkCommand)) {
			st.setString(1, dbname);
			st.execute();
			try (ResultSet rs = st.getResultSet()) {
				rs.next();
				return rs.getBoolean(1);
			}
		} catch (SQLException e) {
			log.error("Failed to query database existence: " + dbname);
			throw e;
		}
	}

	private void createDB(Connection connection, String dbname) throws Exception {
		String createCommand = "CREATE DATABASE " + dbname + " WITH TEMPLATE = template0 ENCODING = 'UTF8'";
		try (Statement st = connection.createStatement()) {
			st.execute(createCommand);
		} catch (SQLException e) {
			log.error("Failed to create database: " + dbname);
			throw e;
		}
	}

	private void checkDrillthroughPersistence(Connection connection, ISettingsProvider properties) throws Exception {
		String dbname = properties.getProperty("colibri.pgw.drill", "colibridrill");
		if (!dbExists(connection, dbname)) {
			createDB(connection, dbname);
		}
	}

	private void checkTemporaryPersistence(Connection connection, ISettingsProvider properties) throws Exception {
		String dbname = properties.getProperty("colibri.pgw.store", "colibristore");
		if (!dbExists(connection, dbname)) {
			createDB(connection, dbname);
			String connectionUrl = "jdbc:postgresql://" + properties.getProperty("colibri.pgw.host", "localhost") + ":"
					+ properties.getProperty("colibri.pgw.port", "5432") + "/" + dbname;
			try (Connection colibriConn = DriverManager.getConnection(connectionUrl, properties.getProperty("colibri.pgw.user"),
					properties.getProperty("colibri.pgw.password"))) {
				try (InputStream is = this.getClass().getResourceAsStream("temporary.sql")) {
					String command = IOUtils.toString(new InputStreamReader(is));
					try (Statement statement = colibriConn.createStatement()) {
						statement.execute(command);
					} catch (SQLException e) {
						log.error("Failed to populate database " + dbname + ": " + Errors.describe(e));
						throw e;
					}
				}
			}
		}
	}

	private void checkDatabases() {
		try {
			ISettingsProvider properties = Settings.getInstance().getExternalProperties();
			Class.forName(org.postgresql.Driver.class.getCanonicalName());
			String connectionURL = "jdbc:postgresql://" + properties.getProperty("colibri.pgw.host", "localhost") + ":"
					+ properties.getProperty("colibri.pgw.port", "5432") + "/postgres";
			try (Connection connection = DriverManager.getConnection(connectionURL, properties.getProperty("colibri.pgw.user"),
					properties.getProperty("colibri.pgw.password"))) {
				checkTemporaryPersistence(connection, properties);
				checkDrillthroughPersistence(connection, properties);
			}
		} catch (Exception e) {
			log.error("Failed to check etl databases: " + Errors.describe(e), Errors.internal(e));
		}
	}

	private void initETLCoreSettings(ServletContext context) {
		String rootPath = context != null ? context.getRealPath("/") : null;
		if (rootPath == null) {
			rootPath = System.getenv().getOrDefault("COLIBRI_RUNTIME_HOME", "/opt/colibri");
		}
		new File(rootPath).mkdirs();

		// set once here and fixed from then on (a getInstance() elsewhere before this point no longer matters)
		String dataDir = getEtlDataDir();
		String configDir = etlConfigDir;
		try {
			Settings.initDirectories(rootPath, dataDir == null || FileUtil.isAbsolute(dataDir) ? dataDir : rootPath + "/" + dataDir,
					configDir == null || FileUtil.isAbsolute(configDir) ? configDir : rootPath + "/" + configDir);
		} catch (IOException e) {
			log.error("Can't set the etl directories (root " + rootPath + ", data " + dataDir + ", config " + configDir + "): " + Errors.describe(e));
		}
			// silences warning: SAX Feature unsupported [log suppressed for 5 minutes]
			// http://javax.xml.XMLConstants/property/accessExternalStylesheet
			// this warning is caused when using Xalan 2.7.2 as default transformer (we do)
			// instead of JDK internal class
			// com.sun.org.apache.xalan.internal.xsltc.trax.TransformerFactoryImpl
		org.jboss.logmanager.LogContext.getLogContext().getLogger("org.apache.poi.util.XMLHelper").setLevel(org.jboss.logmanager.Level.ERROR);

		Config config = ConfigProvider.getConfig();

		// set colibri backend delegate managers
		StateManager.setInstance(stateManager);
		DatastoreManager.setInstance(storeManager);
		StreamManager.setInstance(streamManager);
		FileLocationManager.setProvider(FileLocation.FILEMANAGER, fileManagerProvider);
		FileLocationManager.setProvider(FileLocation.S3, new S3FileProvider(config.getValue("colibri.s3.region", String.class)));
		FileLocationManager.setProvider(FileLocation.SFTP, new SFTPFileProvider());
		PersistenceSelection.setPersistenceSelector(new ColibriPersistenceSelector());
		MailUtil.setMailBridge(mailBridge);
		paloShared = config.getValue("colibri.olap.shared", String.class);
		OlapAPI.setPaloShared(paloShared);
		Authenticator.setInstance(etlAuthenticator);
		Executor.setTracer(tracer);
		Settings.getInstance().setExternalProperties(new ISettingsProvider() {
			@Override
			public String getProperty(String key) {
				return config.getValue(key, String.class);
			}

			@Override
			public String getProperty(String key, String defaultValue) {
				Optional<String> optional = config.getOptionalValue(key, String.class);
				if (optional.isPresent()) {
					return optional.get();
				} else {
					return defaultValue;
				}
			}
		});
		// OLAP loads skip databases that are copies transferred from another installation (colibriweb-architecture §3.14)
		com.proclos.etl.core.connection.TransferredDatabases.setProvider(name -> io.quarkus.narayana.jta.QuarkusTransaction.joiningExisting()
				.call(() -> io.quarkus.arc.Arc.container().instance(com.proclos.colibriweb.olap.transfer.OlapTransferService.class).get().isTransferred(name)));
		checkDatabases();
		// cleanup ETL working database
		try (IRelationalConnection c = InternalConnectionManager.getInstance().getInternalConnectionInstance(null); Statement st = c.open().createStatement()) {
			st.execute(
					"select nspname from pg_catalog.pg_namespace where nspname not in ('information_schema', 'pg_catalog', 'public') and nspname not like 'pg_toast%' and nspname not like 'pg_temp_%'");
			List<String> schemas = new ArrayList<>();
			try (ResultSet result = st.getResultSet()) {
				while (result.next()) {
					schemas.add(result.getString(1));
				}
			}
			for (String schema : schemas) {
				st.execute("DROP SCHEMA " + c.getIdentifierQuote() + schema + c.getIdentifierQuote() + " CASCADE");
			}
			c.commit();
		} catch (Exception e) {
			log.error("Failed to clean etl working database: ", e);
		}
		GroovyMathInitializer.allowNullMathematics();
	}

	public Future<?> invokeExecution(Long componentId, Long executionId, String type, boolean persistent, boolean mailOnError, ColibriUser user) {
		JobDescriptor descriptor = new JobDescriptor();
		descriptor.setComponentId(componentId);
		descriptor.setExecutionId(executionId);
		descriptor.setPersistent(persistent);
		descriptor.setUser(user);
		descriptor.setMailOnError(mailOnError);
		descriptor.setType(type);
		return executorService.submit(() -> jobRunner.run(descriptor));
	}

	public Future<?> invokeExecution(Long componentId, Long executionId, boolean persistent, ColibriUser user) {
		return invokeExecution(componentId, executionId, JOB, persistent, false, user);
	}

	public void invokeExecution(String interval, Long componentId, String locatorString, ColibriUser user, String type) {
		JobDescriptor descriptor = new JobDescriptor();
		descriptor.setComponentId(componentId);
		descriptor.setJobName(locatorString);
		descriptor.setExecutionId(null); // yet to be defined
		descriptor.setPersistent(true);
		descriptor.setUser(user);
		descriptor.setDescription(interval);
		if (type != null) {
			descriptor.setType(type);
		}
		if (interval == null) {
			executorService.submit(() -> jobRunner.run(descriptor));
		} else {
			scheduleNextRun(componentId, interval, descriptor, new Date());
		}
	}

	/**
	 * Schedules the next run of a job by its cron expression; each run schedules the one after it. Each time is computed
	 * anew, so a daily job stays at its hour across a daylight saving change (a fixed rate of 24 hours did not). A run that
	 * is cancelled ({@link #cancelJob(Long)}) or replaced in {@code futures} schedules nothing more.
	 */
	private void scheduleNextRun(Long componentId, String interval, JobDescriptor descriptor, Date after) {
		Date next = jobRunner.getNextRunTime(interval, after);
		if (next == null) {
			return;
		}
		long delay = Math.max(0, next.getTime() - System.currentTimeMillis());
		synchronized (futures) {
			ScheduledFuture<?>[] self = new ScheduledFuture<?>[1];
			self[0] = executorService.schedule(() -> {
				synchronized (futures) {
					if (futures.get(componentId) != self[0]) {
						return; // cancelled or rescheduled meanwhile
					}
				}
				try {
					jobRunner.run(descriptor);
				} finally {
					synchronized (futures) {
						if (futures.get(componentId) == self[0]) {
							// after the planned time, not after now: a run that fires a little early must not run twice
							scheduleNextRun(componentId, interval, descriptor, new Date(Math.max(System.currentTimeMillis(), next.getTime())));
						}
					}
				}
			}, delay, TimeUnit.MILLISECONDS);
			futures.put(componentId, self[0]);
		}
		log.info("Next run of " + descriptor.getJobName() + " (" + interval + ") at " + next);
	}

	public void setCronEnabled(Boolean cronEnabled) {
		this.cronEnabled = cronEnabled;
	}

	public void setMailEnabled(Boolean mailEnabled) {
		this.mailEnabled = mailEnabled;
	}

	public List<ExecutionState> getActiveExecutions() {
		return Executor.getInstance().getActiveExecutions();
	}

	public List<HttpSessionManager.UserSession> getActiveUsers() {
		return HttpSessionManager.getInstance().getSessions();
	}

	public String getVersion() {
		return version;
	}

	public String getVersionDate() {
		return versionDate;
	}

	public String getCountry() {
		return country;
	}

	public void setCountry(String country) {
		this.country = country;
	}

	public String getLanguage() {
		return language;
	}

	public void setLanguage(String language) {
		this.language = language;
	}

	public String getPaloShared() {
		return paloShared;
	}

	public void setPaloShared(String paloShared) {
		this.paloShared = paloShared;
	}

	public Integer getMaxComponentVersions() {
		return maxComponentVersions;
	}

	public void setMaxComponentVersions(Integer maxComponentVersions) {
		this.maxComponentVersions = maxComponentVersions;
	}

	public String getConnectionInfo() {
		try {
		} catch (Exception e) {
			log.warn("Connection info not read: " + Errors.describe(e), e);
		}
		return null;
	}

	public String getHostname() {
		try {
			return InetAddress.getLocalHost().getHostName();
		} catch (UnknownHostException e) {
			return "Unknown";
		}
	}

	public String getHostIP() {
		try {
			return InetAddress.getLocalHost().getHostAddress();
		} catch (UnknownHostException e) {
			return "Unknown";
		}
	}

	public String getEtlDataDir() {
		return etlDataDir;
	}

	public void setEtlDataDir(String etlDataDir) {
		this.etlDataDir = etlDataDir;
	}

	public Integer getTreeNodeMaxRows() {
		return treeNodeMaxRows;
	}

	public void setTreeNodeMaxRows(Integer treeNodeMaxRows) {
		this.treeNodeMaxRows = treeNodeMaxRows;
	}

	/**
	 * Makes the scheduler follow a job's schedule after a save (job editor, ETL API, an import that applies the file's
	 * schedule): a job scheduled and not manual runs by its interval; a service that is not manual is started at once when
	 * {@code changed} (after the commit), unless it is under way already (running, or waiting for its rerun); anything else
	 * is not scheduled. With {@code changed} false a scheduled job keeps its next run and a service is left as it is. Nothing is started while
	 * scheduled jobs are switched off ({@code colibri.etl.cron.enabled=false}): the schedule takes effect at the next start
	 * with them on.
	 */
	public void applySchedule(Job job, boolean changed, ColibriUser user) {
		boolean manual = !Boolean.FALSE.equals(job.getIsManual());
		boolean service = Boolean.TRUE.equals(job.getIsService());
		boolean scheduled = job.getInterval() != null && !manual && !service;
		if (!scheduled || changed) {
			cancelJob(job.getId());
		}
		String locator = new Locator().add(job.getProject().getName()).add(ITypes.Jobs).add(job.getName()).toString();
		if (!Boolean.TRUE.equals(getCronEnabled())) {
			if (scheduled || (service && !manual)) {
				log.info("Job " + locator + " not started: scheduled jobs are switched off (colibri.etl.cron.enabled=false)");
			}
			return;
		}
		if (service && !manual) {
			if (!changed) {
				return; // a save that changes nothing does not start a service someone stopped
			}
			if (isServiceUnderWay(job)) {
				log.info("Service " + locator + " is under way already");
			} else {
				Long id = job.getId();
				afterCommit(() -> {
					invokeExecution(null, id, locator, user, JobDescriptor.SERVICE);
					log.info("Service " + locator + " started");
				});
			}
		} else if (scheduled && getFuture(job.getId()) == null) {
			invokeExecution(job.getInterval().getName(), job.getId(), locator, user, null);
		}
	}

	/**
	 * Runs {@code start} once the current transaction has committed (the run reads the job's flags anew, in a transaction
	 * of its own), at once without one; not at all on a rollback.
	 */
	private void afterCommit(Runnable start) {
		if (transactions.getTransactionStatus() != Status.STATUS_ACTIVE) {
			start.run();
			return;
		}
		transactions.registerInterposedSynchronization(new Synchronization() {
			@Override
			public void beforeCompletion() {
			}

			@Override
			public void afterCompletion(int status) {
				if (status == Status.STATUS_COMMITTED) {
					start.run();
				}
			}
		});
	}

	/** A service runs (a top-level execution of the job is active) or waits for its rerun. */
	public boolean isServiceUnderWay(Job job) {
		if (jobRunner.hasServiceRerun(job.getId())) {
			return true;
		}
		String project = job.getProject().getName();
		for (ExecutionState state : Executor.getInstance().getActiveExecutions()) {
			if (state.getParentId() == null && project.equals(state.getProject()) && job.getName().equals(state.getName())) {
				return true;
			}
		}
		return false;
	}

	public void cancelJob(Long id) {
		ScheduledFuture<?> future;
		synchronized (futures) {
			future = futures.remove(id);
		}
		if (future != null) {
			future.cancel(true);
		}
	}

	public ScheduledFuture<?> getFuture(Long id) {
		synchronized (futures) {
			return futures.get(id);
		}
	}

	/**
	 * Deregisters the JDBC drivers this application instance loaded -- those whose classloader is the
	 * application's own or a descendant of it --
	 * so they don't pin a discarded classloader. Drivers from a classloader that outlives the
	 * application are left alone: in Quarkus dev mode the dependency jars (postgres, mysql, ...) sit in
	 * the base classloader, which survives live restarts, and their self-registration only ever runs
	 * once; deregistering them made every raw DriverManager connection fail with "No suitable driver"
	 * after the first restart. In a packaged app everything shares the application classloader, so all
	 * drivers are still deregistered at shutdown, as before.
	 */
	/**
	 * Runs the migrations listed in {@code colibri.system.migration} that aren't recorded in
	 * {@code SystemMigration} yet, in list order, <b>each in its own transaction</b> together with
	 * its record. A failing migration ({@code false} or an exception) is rolled back alone and stops
	 * the run: later migrations may depend on it. Earlier ones stay committed. (All of them used to
	 * share one transaction, so a failure also rolled back migrations that had succeeded before it in
	 * the same run -- including their SystemMigration records -- and the run went on regardless.) A listed
	 * migration whose class this build doesn't have (one of the private part, {@code src/ticketing}, in a public
	 * build) is skipped with a log line and not recorded.
	 */
	/**
	 * The migrations of {@code colibri.system.migration} as {@link #runSystemMigrations} sees them: recorded (applied),
	 * not in this build (skipped), and the rest (pending: not run yet, or stopped by a failure before them).
	 */
	public record MigrationState(List<String> listed, List<String> applied, List<String> pending, List<String> notInBuild) {
	}

	/** The state of the listed migrations on this database ({@link MigrationState}). */
	public MigrationState migrationState(EntityManager manager) {
		List<String> listed = new ArrayList<>();
		for (String m : ConfigProvider.getConfig().getOptionalValue("colibri.system.migration", String.class).orElse("").split(",")) {
			if (!m.isBlank()) {
				listed.add(m.trim());
			}
		}
		List<String> done = manager.createQuery("select name from SystemMigration order by name", String.class).getResultList();
		List<String> applied = new ArrayList<>(), pending = new ArrayList<>(), notInBuild = new ArrayList<>();
		for (String m : listed) {
			if (done.contains(m)) {
				applied.add(m);
			} else if (migrationClass(m) == null) {
				notInBuild.add(m);
			} else {
				pending.add(m);
			}
		}
		return new MigrationState(listed, applied, pending, notInBuild);
	}

	/** The class of migration {@code name}, or null if this build doesn't have it. */
	private Class<?> migrationClass(String name) {
		try {
			return Class.forName(this.getClass().getPackage().getName() + ".migration." + name);
		} catch (ClassNotFoundException e) {
			return null;
		}
	}

	private void runSystemMigrations(EntityManager manager) {
		Optional<String> migrationSetting = ConfigProvider.getConfig().getOptionalValue("colibri.system.migration", String.class);
		if (migrationSetting.isEmpty()) {
			return;
		}
		List<String> done;
		try {
			done = manager.createQuery("select name from SystemMigration", String.class).getResultList();
		} catch (Exception e) { // never let migration bookkeeping break the rest of startup
			log.error("Cannot read applied system migrations -- skipping migrations: " + e.getMessage(), e);
			return;
		}
		for (String m : migrationSetting.get().split(",")) {
			m = m.trim();
			if (m.isEmpty() || done.contains(m)) {
				continue;
			}
			boolean success = false;
			Class<?> clazz = migrationClass(m);
			if (clazz == null) {
				// a migration of a part this build leaves out (src/ticketing, the public build): not recorded, so it
				// runs once a build with that part starts on this database
				log.info("System migration " + m + " is not part of this build -- skipped");
				continue;
			}
			try {
				if (!IMigration.class.isAssignableFrom(clazz)) {
					log.error("System migration " + m + " is not an IMigration -- stopping migrations");
					return;
				}
				IMigration migration = (IMigration) clazz.getConstructor().newInstance();
				manager.getTransaction().begin();
				if (migration.migrate(manager)) {
					SystemMigration sm = new SystemMigration();
					sm.setName(m);
					manager.persist(sm);
					manager.getTransaction().commit();
					success = true;
					log.info("System migration " + m + " applied");
				}
			} catch (Exception e) {
				log.error("System migration " + m + " failed: " + e.getMessage(), e);
			} finally {
				if (manager.getTransaction().isActive()) {
					manager.getTransaction().rollback();
				}
			}
			if (!success) {
				log.error("System migration " + m + " was not applied (rolled back) -- skipping the migrations after it until it succeeds");
				return;
			}
		}
	}

	private void unregisterDrivers() {
		ClassLoader application = TaskController.class.getClassLoader();
		Enumeration<Driver> drivers = DriverManager.getDrivers();
		while (drivers.hasMoreElements()) {
			Driver driver = drivers.nextElement();
			if (!isLoadedBy(driver.getClass().getClassLoader(), application)) {
				log.debug("Keeping jdbc driver from an outliving classloader: " + driver);
				continue;
			}
			try {
				DriverManager.deregisterDriver(driver);
				log.info("Deregistering jdbc driver: " + driver);
			} catch (SQLException e) {
				log.error("Error deregistering jdbc driver " + driver);
			}
		}
	}

	/** Whether {@code loader} is {@code ancestor} or one of its descendants. */
	static boolean isLoadedBy(ClassLoader loader, ClassLoader ancestor) {
		for (ClassLoader l = loader; l != null; l = l.getParent()) {
			if (l == ancestor) {
				return true;
			}
		}
		return false;
	}

	public void shutdown(@Observes ShutdownEvent ev) {
		try {
			InternalConnectionManager.getInstance().shutDown();
		} catch (ConfigurationException e) {
			log.warn("Error on shutdown of internal connection manager: " + Errors.describe(e));
		}
		ScriptManager.getInstance().close();
		unregisterDrivers();
	}

}
