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

package com.proclos.etl.core.component;

import com.proclos.etl.core.util.Errors;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import javax.xml.XMLConstants;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

import com.proclos.etl.core.connection.ConnectionFactory;
import com.proclos.etl.core.connection.IConnection;
import com.proclos.etl.core.context.IContext;
import com.proclos.etl.core.extract.ExtractFactory;
import com.proclos.etl.core.extract.IExtract;
import com.proclos.etl.core.function.FunctionFactory;
import com.proclos.etl.core.function.IFunction;
import com.proclos.etl.core.job.IJob;
import com.proclos.etl.core.job.JobFactory;
import com.proclos.etl.core.load.ILoad;
import com.proclos.etl.core.load.LoadFactory;
import com.proclos.etl.core.project.IProject;
import com.proclos.etl.core.project.ProjectFactory;
import com.proclos.etl.core.transform.ITransform;
import com.proclos.etl.core.transform.TransformFactory;
import com.proclos.etl.core.util.XMLUtil;

/**
 * Factory class for all components defined in the component registry built from one or more component.xml files.
 * 
 * @author gerhard
 * @author Christian Schwarzinger
 *
 */

public class ComponentFactory {
	/**
	 * Custom handler for parsing component.xml files and constructing ComponentDescriptors
	 * 
	 * @author Christian Schwarzinger
	 *
	 */
	private class ComponentParser extends DefaultHandler {

		private ComponentDescriptor currentComp;
		private String scope;
		private String paramName;

		@Override
		public void startElement(String nsUri, String name, String qName, Attributes attributes) throws SAXException {
			super.startElement(nsUri, name, qName, attributes);
			// TODO: check nameSpace here too
			if (name.equals("component")) {
				String compName = attributes.getValue("name");
				String compLabel = attributes.getValue("label");
				String className = attributes.getValue("class");
				Boolean def = Boolean.valueOf(attributes.getValue("default"));
				String modes = attributes.getValue("modes");
				String status = attributes.getValue("status");
				String caption = attributes.getValue("caption", compName);
				String connectionList = attributes.getValue("connectionList"); // added by Kais
				currentComp = new ComponentDescriptor(compName, compLabel, className, scope, def, caption, connectionList, modes, status);
			} else if (name.equals("parameter")) {
				paramName = attributes.getValue("name");
			} else {
				scope = name;
			}
		}

		@Override
		public void characters(char[] ch, int start, int length) throws SAXException {
			super.characters(ch, start, length);
			if (currentComp != null && paramName != null) {
				currentComp.addParameter(paramName, String.valueOf(ch).substring(start, start + length).trim());
			}
		}

		@Override
		public void endElement(String uri, String localName, String name) throws SAXException {
			super.endElement(uri, localName, name);
			// TODO: check nameSpace here too
			if (name.equalsIgnoreCase("component")) {
				// TODO: check if currentComp is not Empty
				if (currentComp != null) {
					componentMap.put(currentComp.getQName().toLowerCase(), currentComp);
					currentComp = null;
				}
			} else if (name.equals("parameter")) {
				paramName = null;
			} else {
				scope = null;
			}
		}

		@Override
		public void startDocument() throws SAXException {
			super.startDocument();
			currentComp = null;
			scope = null;
		}

		@Override
		public void error(SAXParseException e) throws SAXException {
			super.error(e);
			log.error(e.getMessage());
			throw e;
		}

		@Override
		public void fatalError(SAXParseException e) throws SAXException {
			super.fatalError(e);
			log.error("Fatal :" + e.getMessage());
			throw e;
		}

		@Override
		public void warning(SAXParseException e) throws SAXException {
			super.warning(e);
			log.warn(e.getMessage());
		}
	}

	private static final Logger log = LogManager.getLogger(ComponentFactory.class);

	private Map<String, ComponentDescriptor> componentMap = new HashMap<String, ComponentDescriptor>();

	private static ComponentFactory instance;

	private ComponentParser parser = new ComponentParser();

	private ComponentFactory() {
		super();
	}

	/**
	 * gets the factory instance. Parses all component.xml files found in the directories below the config directory.
	 * 
	 * @return the factory instance
	 * @throws IllegalStateException if one of the files can't be read: without it, its component types would be missing in every project
	 */
	public static synchronized ComponentFactory getInstance() {
		if (instance == null) {
			ComponentFactory factory = new ComponentFactory();
			ClassLoader loader = ComponentFactory.class.getClassLoader();
			try {
				for (String resourcePath : discoverComponentXmlResources("META-INF/resources/WEB-INF/config")) {
					factory.readRegistry(resourcePath, loader.getResourceAsStream(resourcePath));
				}
				// check for component.xml's bundled within jar files
				for (Enumeration<URL> urls = loader.getResources("META-INF/com.proclos.etl/component.xml"); urls.hasMoreElements();) {
					URL url = urls.nextElement();
					log.info("Found component.xml at: " + url);
					factory.readRegistry(url.toString(), url.openStream());
				}
			} catch (IOException e) {
				throw new IllegalStateException("The component registries can't be read: " + Errors.describe(e), e);
			}
			instance = factory; // only a complete one
		}
		return instance;
	}

	/**
	 * loads a class the component registry names (a component, its category, its persistor), with the application's class loader.
	 *
	 * @param className the full class name
	 * @return the class
	 * @throws ClassNotFoundException if the application has no such class
	 */
	public static Class<?> loadClass(String className) throws ClassNotFoundException {
		return ComponentFactory.class.getClassLoader().loadClass(className);
	}

	private static List<String> discoverComponentXmlResources(String configRoot) throws IOException {
		List<String> resources = new ArrayList<>();
		Enumeration<URL> rootUrls = ComponentFactory.class.getClassLoader().getResources(configRoot);
		while (rootUrls.hasMoreElements()) {
			URL rootUrl = rootUrls.nextElement();
			if ("file".equals(rootUrl.getProtocol())) {
				Path rootPath;
				try {
					rootPath = Path.of(rootUrl.toURI());
				} catch (Exception e) {
					throw new IOException("Failed to resolve component config root", e);
				}
				try (var paths = Files.walk(rootPath)) {
					paths.filter(Files::isRegularFile)
							.filter(path -> path.getFileName().toString().equals("component.xml"))
							.forEach(path -> resources.add(configRoot + "/" + rootPath.relativize(path).toString().replace('\\', '/')));
				}
			} else if ("jar".equals(rootUrl.getProtocol())) {
				JarURLConnection connection = (JarURLConnection) rootUrl.openConnection();
				String prefix = connection.getEntryName();
				if (!prefix.endsWith("/")) {
					prefix = prefix + "/";
				}
				try (JarFile jarFile = connection.getJarFile()) {
					Enumeration<JarEntry> entries = jarFile.entries();
					while (entries.hasMoreElements()) {
						JarEntry entry = entries.nextElement();
						String name = entry.getName();
						if (!entry.isDirectory() && name.startsWith(prefix) && name.endsWith("/component.xml")) {
							resources.add(name);
						}
					}
				}
			}
		}
		Collections.sort(resources);
		return resources;
	}

	private void readRegistry(String name, InputStream content) {
		if (content == null) {
			throw new IllegalStateException("The component registry " + name + " can't be opened.");
		}
		try (content) {
			loadConfiguration(new InputSource(new InputStreamReader(content, StandardCharsets.UTF_8)));
		} catch (SAXParseException e) {
			throw new IllegalStateException("The component registry " + name + " is not valid, line " + e.getLineNumber() + ": " + e.getMessage(), e);
		} catch (SAXException | IOException | ParserConfigurationException e) {
			throw new IllegalStateException("The component registry " + name + " can't be read: " + Errors.describe(e), e);
		}
	}

	/**
	 * creates an IConnection component with the settings specified.
	 * 
	 * @param name
	 *            the name of the component as registered
	 * @param manager
	 *            the parent holding this component
	 * @param context
	 *            the context this component should be created in.
	 * @param config
	 *            the xml config defining the component.
	 * @return the object implementing the IConnection interface
	 * @throws CreationException
	 */
	public IConnection createConnection(String name, ILocatable manager, IContext context, Element config) throws CreationException {
		ComponentDescriptor cd = getComponentDescriptor(name, ITypes.Connections);
		if (cd != null) {
			return ConnectionFactory.getInstance().newConnection(cd, manager, context, config);
		}
		throw new CreationException("Connection type " + name + " not found.");
	}

	/**
	 * creates an ILoad component with the settings specified.
	 * 
	 * @param name
	 *            the name of the component as registered
	 * @param manager
	 *            the parent holding this component
	 * @param context
	 *            the context this component should be created in.
	 * @param config
	 *            the xml config defining the component.
	 * @return the object implementing the ILoad interface
	 * @throws CreationException
	 */
	public ILoad createLoad(String name, ILocatable manager, IContext context, Element config) throws CreationException {
		ComponentDescriptor cd = getComponentDescriptor(name, ITypes.Loads);
		if (cd != null) {
			return LoadFactory.getInstance().newLoad(cd, manager, context, config);
		}
		throw new CreationException("Load type " + name + " not found.");
	}

	/**
	 * creates an IExtract component with the settings specified.
	 * 
	 * @param name
	 *            the name of the component as registered
	 * @param manager
	 *            the parent holding this component
	 * @param context
	 *            the context this component should be created in.
	 * @param config
	 *            the xml config defining the component.
	 * @return the object implementing the IExtract interface
	 * @throws CreationException
	 */
	public IExtract createExtract(String name, ILocatable manager, IContext context, Element config) throws CreationException {
		ComponentDescriptor cd = getComponentDescriptor(name, ITypes.Extracts);
		if (cd != null) {
			return ExtractFactory.getInstance().newExtract(cd, manager, context, config);
		}
		throw new CreationException("Extract type " + name + " not found.");
	}

	/**
	 * creates an ITransformer component with the settings specified.
	 * 
	 * @param name
	 *            the name of the component as registered
	 * @param manager
	 *            the parent holding this component
	 * @param context
	 *            the context this component should be created in.
	 * @param config
	 *            the xml config defining the component.
	 * @return the object implementing the ITransformer interface
	 * @throws CreationException
	 */
	public IFunction createFunction(String name, ILocatable manager, IContext context, Element config) throws CreationException {
		ComponentDescriptor cd = getComponentDescriptor(name, ITypes.Functions);
		if (cd != null) {
			return FunctionFactory.getInstance().newFunction(cd, manager, context, config);
		}
		throw new CreationException("Function type " + name + " not found.");
	}

	/**
	 * creates an ITransform component with the settings specified.
	 * 
	 * @param name
	 *            the name of the component as registered
	 * @param manager
	 *            the parent holding this component
	 * @param context
	 *            the context this component should be created in.
	 * @param config
	 *            the xml config defining the component.
	 * @return the object implementing the ITransform interface
	 * @throws CreationException
	 */
	public ITransform createTransform(String name, ILocatable manager, IContext context, Element config) throws CreationException {
		ComponentDescriptor cd = getComponentDescriptor(name, ITypes.Transforms);
		if (cd != null) {
			return TransformFactory.getInstance().newTransform(cd, manager, context, config);
		}
		throw new CreationException("Transform type " + name + " not found.");
	}

	/**
	 * creates an IProject component with the settings specified.
	 * 
	 * @param name
	 *            the name of the component as registered
	 * @param manager
	 *            the parent holding this component
	 * @param config
	 *            the xml config defining the component.
	 * @return the object implementing the IProject interface
	 * @throws CreationException
	 */
	public IProject createProject(String name, ILocatable manager, Element config) throws CreationException {
		ComponentDescriptor cd = getComponentDescriptor(name, ITypes.Projects);
		if (cd != null) {
			return ProjectFactory.getInstance().newProject(cd, manager, config);
		}
		throw new CreationException("Project type " + name + " not found. Verify the ETL Server configuration");
	}

	/**
	 * creates an IJob component with the settings specified.
	 * 
	 * @param name
	 *            the name of the component as registered
	 * @param manager
	 *            the parent holding this component
	 * @param context
	 *            the context this component should be created in.
	 * @param config
	 *            the xml config defining the component.
	 * @return the object implementing the IJob interface
	 * @throws CreationException
	 */
	public IJob createJob(String name, ILocatable manager, IContext context, Element config) throws CreationException {
		ComponentDescriptor cd = getComponentDescriptor(name, ITypes.Jobs);
		if (cd != null) {
			return JobFactory.getInstance().newJob(cd, manager, context, config);
		}
		throw new CreationException("Job type " + name + " not found.");
	}

	/**
	 * gets the ComponentDescriptors for all production components. experimental, deprecated and inactive components are not listed in the result.
	 * 
	 * @param scope
	 *            the scope of the components as in the component.xml e.g. extracts
	 * @return a list of ComponentDescriptors
	 */
	public List<ComponentDescriptor> getComponentDescriptors(String scope) {
		ArrayList<ComponentDescriptor> result = new ArrayList<ComponentDescriptor>();
		for (ComponentDescriptor i : componentMap.values()) {
			if (i.getScope().equalsIgnoreCase(scope) && i.isProductional()) {
				result.add(i);
			}
		}
		return result;
	}

	/**
	 * gets the ComponentDescriptors for all production components in sorted order on component name
	 * 
	 * @param scope
	 *            the scope of the components as in the component.xml e.g. extracts
	 * @return a list of ComponentDescriptors
	 */
	public List<ComponentDescriptor> getComponentDescriptorsSorted(String scope) {
		List<ComponentDescriptor> result = getComponentDescriptors(scope);
		Collections.sort(result);
		return result;
	}

	/**
	 * gets a ComponentDescriptor by name
	 * 
	 * @param name
	 *            the name of the registered component
	 * @param type
	 *            the type of the registered component as in the component.xml
	 * @return the ComponentDescriptor
	 */
	public ComponentDescriptor getComponentDescriptor(String name, String type) {

		if (name == null) {
			// Determine default component if no component is specified
			for (ComponentDescriptor i : componentMap.values()) {
				if (i.getScope().equalsIgnoreCase(type) && i.isDefault()) {
					log.debug("Component " + name + " not found. Falling back to default.");
					return i;
				}
			}
			return null;
		} else {
			return componentMap.get((type + '.' + name).toLowerCase());
		}
	}

	/**
	 * parses and validates a component registry from a sax input source
	 * 
	 * @param s
	 *            the input source
	 * @throws SAXException
	 * @throws IOException
	 * @throws ParserConfigurationException
	 */
	private void loadConfiguration(InputSource s) throws SAXException, IOException, ParserConfigurationException {
		SchemaFactory sf = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
		InputStream is = this.getClass().getResourceAsStream("component.xsd");
		Schema schema = sf.newSchema(new StreamSource(is));

		SAXParserFactory spf = XMLUtil.getSAXFactory();
		spf.setNamespaceAware(true);
		spf.setFeature("http://xml.org/sax/features/namespace-prefixes", true);
		spf.setFeature("http://xml.org/sax/features/namespaces", true);

		spf.setSchema(schema);

		SAXParser sp = spf.newSAXParser();
		sp.parse(s, parser);

	}

}
