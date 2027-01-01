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

package com.proclos.colibriweb.modules.etl;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proclos.colibriweb.ai.ModelClient;
import com.proclos.colibriweb.editors.etl.ETLComponentEditor;
import com.proclos.colibriweb.entity.etl.Component;
import com.proclos.colibriweb.entity.etl.ComponentTypes;
import com.proclos.colibriweb.entity.etl.Load;
import com.proclos.colibriweb.etl.ElementPreview;
import com.proclos.colibriweb.olap.LocaleUtil;
import com.proclos.colibriweb.util.ETLLocatorUtil;
import com.proclos.etl.core.util.DimensionMetadataUtil;
import com.proclos.etl.core.util.Errors;

import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.persistence.EntityManager;

/**
 * The DimensionLoad's meanings (plan ai-mcp-integration §7.6): reads the elements the load's source delivers, shows a
 * meaning beside each for the designer to write, and puts them into the load's configuration
 * ({@code <meanings><meaning element="…">text</meaning></meanings>}); saving the load keeps them, the load writes them
 * as {@code #_meaning_}. The installation's AI model ({@link ModelClient}) can suggest meanings for elements whose names
 * look opaque; the designer accepts, edits or rejects each. A public class of its own (reached as
 * {@code loadModule.meanings}): EL cannot call methods declared only in the module's nested editor.
 */
public class MeaningsPanel implements Serializable {

	private static final long serialVersionUID = 1L;
	private static final Logger log = LogManager.getLogger(MeaningsPanel.class);
	private static final ObjectMapper JSON = new ObjectMapper();

	/** Elements read from the source at most. */
	static final int MAX_ELEMENTS = 5000;
	/** Elements sent to the model in one suggestion request at most. */
	static final int MAX_SUGGEST = 150;
	static final String MEANING = DimensionMetadataUtil.ATT_MEANING.getName();

	/** One element of the source: its meaning in the configuration, the one its source column gives, a suggestion. */
	public static class Row implements Serializable {
		private static final long serialVersionUID = 1L;
		private final String element;
		private final String context;
		private final String fromSource;
		private String meaning;
		private String suggestion;
		private String confidence;
		private boolean unclear;

		Row(String element, String context, String fromSource, String meaning) {
			this.element = element;
			this.context = context;
			this.fromSource = fromSource;
			this.meaning = meaning;
		}

		public String getElement() {
			return element;
		}

		/** The element's other attributes, shortened: what the designer and the model see beside the name. */
		public String getContext() {
			return context;
		}

		public String getFromSource() {
			return fromSource;
		}

		public String getMeaning() {
			return meaning;
		}

		public void setMeaning(String meaning) {
			this.meaning = meaning;
		}

		public String getSuggestion() {
			return suggestion;
		}

		public String getConfidence() {
			return confidence;
		}

		/** The model found the name opaque but could not say what it means: the designer has to. */
		public boolean isUnclear() {
			return unclear;
		}
	}

	/** A meaning in the configuration whose element the source no longer delivers. */
	public static class Orphan implements Serializable {
		private static final long serialVersionUID = 1L;
		private final String element;
		private final String meaning;
		private boolean keep = true;

		Orphan(String element, String meaning) {
			this.element = element;
			this.meaning = meaning;
		}

		public String getElement() {
			return element;
		}

		public String getMeaning() {
			return meaning;
		}

		public boolean isKeep() {
			return keep;
		}

		public void setKeep(boolean keep) {
			this.keep = keep;
		}
	}

	private final transient ETLComponentEditor<Load> editor;
	private final transient ModelClient model;
	private final transient EntityManager em;
	private final String user;

	private Long loadId;
	private boolean expanded;
	private List<Row> rows;
	private List<Orphan> orphans = List.of();
	private boolean truncated;
	private String filter = "";
	private boolean onlyWithMeaning;
	private String sourceName;

	MeaningsPanel(ETLComponentEditor<Load> editor, ModelClient model, EntityManager em, String user) {
		this.editor = editor;
		this.model = model;
		this.em = em;
		this.user = user;
	}

	/** For loads of type Dimension, outside the XML view. */
	public boolean isAvailable() {
		Load load = editor.getEntity();
		boolean available = load != null && load.getId() != null && "Dimension".equals(load.getType()) && !editor.isXmlMode();
		if (available && !load.getId().equals(loadId)) { // another load in the same view: start over
			loadId = load.getId();
			rows = null;
			orphans = List.of();
			expanded = false;
		}
		return available;
	}

	public boolean isExpanded() {
		return expanded;
	}

	public void toggle() {
		expanded = !expanded;
		if (expanded && rows == null) {
			read();
		}
	}

	public boolean isRead() {
		return rows != null;
	}

	public boolean isTruncated() {
		return truncated;
	}

	public String getSourceName() {
		return sourceName;
	}

	public String getFilter() {
		return filter;
	}

	public void setFilter(String filter) {
		this.filter = filter == null ? "" : filter;
	}

	public boolean isOnlyWithMeaning() {
		return onlyWithMeaning;
	}

	public void setOnlyWithMeaning(boolean onlyWithMeaning) {
		this.onlyWithMeaning = onlyWithMeaning;
	}

	public List<Orphan> getOrphans() {
		return orphans;
	}

	public int getElementCount() {
		return rows == null ? 0 : rows.size();
	}

	public long getMeaningCount() {
		return rows == null ? 0 : rows.stream().filter(r -> !blank(r.meaning)).count();
	}

	public long getSuggestionCount() {
		return rows == null ? 0 : rows.stream().filter(r -> r.suggestion != null || r.unclear).count();
	}

	public boolean isModelConfigured() {
		return model != null && model.isConfigured();
	}

	public String getModelName() {
		return model == null ? "" : model.modelName();
	}

	/** The rows the filter lets through: by element, meaning or context text; optionally only those with a meaning or a suggestion. */
	public List<Row> getVisibleRows() {
		if (rows == null) {
			return List.of();
		}
		String f = filter.trim().toLowerCase(Locale.ROOT);
		return rows.stream().filter(r -> !onlyWithMeaning || !blank(r.meaning) || !blank(r.fromSource) || r.suggestion != null || r.unclear)
				.filter(r -> f.isEmpty() || contains(r.element, f) || contains(r.meaning, f) || contains(r.context, f) || contains(r.fromSource, f))
				.toList();
	}

	/** Reads the source's elements and the meanings the configuration has now. */
	public void read() {
		try {
			Element xml = editor.generateXML();
			Element source = xml.getChild("source");
			sourceName = source == null ? null : source.getAttributeValue("nameref");
			if (blank(sourceName)) {
				error("The load has no source yet");
				return;
			}
			Component component = sourceComponent(sourceName);
			if (component == null) {
				error("Source " + sourceName + " not found among the project's extracts and transforms");
				return;
			}
			ElementPreview.Result result = ElementPreview.read(ETLLocatorUtil.getLocator(component), MAX_ELEMENTS, 300, user);
			Map<String, String> configured = configured(xml);
			int meaningColumn = result.header().indexOf(MEANING);
			Map<String, Row> byElement = new LinkedHashMap<>();
			for (List<String> r : result.rows()) {
				if (r.isEmpty() || byElement.containsKey(r.get(0))) {
					continue;
				}
				String element = r.get(0);
				String fromSource = meaningColumn > 0 && meaningColumn < r.size() ? r.get(meaningColumn) : "";
				byElement.put(element, new Row(element, context(result.header(), r, meaningColumn), fromSource, configured.getOrDefault(element, "")));
			}
			rows = new ArrayList<>(byElement.values());
			truncated = result.truncated();
			List<Orphan> missing = new ArrayList<>();
			configured.forEach((element, meaning) -> {
				if (!byElement.containsKey(element)) {
					missing.add(new Orphan(element, meaning));
				}
			});
			orphans = missing;
			info(rows.size() + " elements read from " + sourceName + (truncated ? " (the first " + MAX_ELEMENTS + ")" : ""));
		} catch (Exception e) {
			log.warn("Meanings: reading the source of load " + editor.getEntity().getName() + " failed: " + Errors.describe(e), e);
			error("The source's elements could not be read: " + Errors.describe(e));
		}
	}

	/** Puts the meanings into the load's configuration; saving the load keeps them. */
	public void apply() {
		if (rows == null) {
			return;
		}
		try {
			Element xml = editor.generateXML();
			xml.removeChildren("meanings");
			Element meanings = new Element("meanings");
			int n = 0;
			for (Row r : rows) {
				if (!blank(r.meaning)) {
					meanings.addContent(new Element("meaning").setAttribute("element", r.element).setText(r.meaning.trim()));
					n++;
				}
			}
			for (Orphan o : orphans) {
				if (o.keep) {
					meanings.addContent(new Element("meaning").setAttribute("element", o.element).setText(o.meaning));
					n++;
				}
			}
			if (n > 0) {
				xml.addContent(meanings);
			}
			orphans = orphans.stream().filter(Orphan::isKeep).toList();
			editor.updateCodeFromModel(xml);
			editor.updateXML();
			info(n + " meanings put into the load: save it to keep them");
		} catch (Exception e) {
			error("The meanings could not be put into the load: " + Errors.describe(e));
		}
	}

	/**
	 * Asks the installation's model which of the elements without a meaning have opaque names, and what they mean; its
	 * answers appear as suggestions, nothing is taken over without the designer.
	 */
	public void suggest() {
		if (rows == null || !isModelConfigured()) {
			return;
		}
		List<Row> candidates = getVisibleRows().stream().filter(r -> blank(r.meaning) && blank(r.fromSource)).limit(MAX_SUGGEST).toList();
		if (candidates.isEmpty()) {
			info("Every shown element has a meaning already");
			return;
		}
		try {
			String answer = model.complete(systemPrompt(), userPrompt(candidates), true);
			int suggested = 0;
			int unclear = 0;
			Map<String, Row> byElement = new LinkedHashMap<>();
			candidates.forEach(r -> byElement.put(r.element, r));
			for (Suggestion s : parse(answer)) {
				Row r = byElement.get(s.element());
				if (r == null || !s.opaque()) {
					continue;
				}
				if (blank(s.meaning())) {
					r.unclear = true;
					r.suggestion = null;
					unclear++;
				} else {
					r.suggestion = s.meaning().trim();
					r.confidence = s.confidence();
					r.unclear = false;
					suggested++;
				}
			}
			info(model.modelName() + ": " + count(suggested, "suggestion", "suggestions") + ", " + count(unclear, "opaque name", "opaque names")
					+ " it can't explain, out of " + count(candidates.size(), "element", "elements") + " asked");
		} catch (ModelClient.ModelException e) {
			error(e.getMessage());
		} catch (Exception e) {
			error("The model's answer could not be read: " + Errors.describe(e));
		}
	}

	public void accept(Row row) {
		if (row.suggestion != null) {
			row.meaning = row.suggestion;
		}
		row.suggestion = null;
		row.unclear = false;
	}

	public void reject(Row row) {
		row.suggestion = null;
		row.unclear = false;
	}

	public void acceptAll() {
		getVisibleRows().stream().filter(r -> r.suggestion != null).forEach(this::accept);
	}

	public void rejectAll() {
		getVisibleRows().forEach(this::reject);
	}

	record Suggestion(String element, boolean opaque, String meaning, String confidence) {
	}

	String systemPrompt() {
		String language = Locale.of(LocaleUtil.getDefaultLanguage()).getDisplayLanguage(Locale.ENGLISH);
		return "You help the designer of an OLAP dimension describe its elements for people and AI models who analyse the data. "
				+ "You get the dimension's name, the load's description and its elements, each with its other attributes. "
				+ "For each element decide whether its name already says what it is to a business user (opaque: false), or not "
				+ "(opaque: true: an abbreviation, a code, an internal category, a technical name). For an opaque element give, where the "
				+ "name, its attributes and its neighbours make it clear, a short meaning in one sentence in " + language
				+ ", and how sure you are (high, medium, low). Never invent: where you cannot tell what an opaque element means, "
				+ "give no meaning (empty), the designer will write it. Answer only with JSON: {\"elements\": [{\"element\": \"…\", "
				+ "\"opaque\": true, \"meaning\": \"…\", \"confidence\": \"medium\"}, …]}, one entry per element you were given.";
	}

	String userPrompt(List<Row> candidates) {
		StringBuilder out = new StringBuilder();
		Element xml;
		try {
			xml = editor.generateXML();
		} catch (Exception e) {
			xml = null;
		}
		Element dimension = xml == null ? null : xml.getChild("dimension");
		String name = dimension != null ? dimension.getAttributeValue("name", editor.getEntity().getName()) : editor.getEntity().getName();
		out.append("Dimension: ").append(name).append('\n');
		String comment = editor.getEntity().getDescription();
		if (!blank(comment)) {
			out.append("Load description: ").append(comment.trim().replaceAll("\\s+", " ")).append('\n');
		}
		List<String> known = rows.stream().filter(r -> !blank(r.meaning)).limit(20).map(r -> r.element + ": " + r.meaning).toList();
		if (!known.isEmpty()) {
			out.append("Meanings the designer has written already (for style and context):\n");
			known.forEach(k -> out.append("- ").append(k).append('\n'));
		}
		out.append("All elements of the dimension, in order (for context): ")
				.append(String.join(", ", rows.stream().limit(300).map(r -> r.element).toList())).append(rows.size() > 300 ? ", …" : "").append('\n');
		out.append("Elements to judge:\n");
		for (Row r : candidates) {
			out.append("- ").append(r.element);
			if (!blank(r.context)) {
				out.append(" [").append(r.context).append(']');
			}
			out.append('\n');
		}
		return out.toString();
	}

	static List<Suggestion> parse(String answer) throws Exception {
		String text = answer.trim();
		int start = text.indexOf('{');
		int end = text.lastIndexOf('}');
		if (start < 0 || end < start) {
			throw new IllegalArgumentException("no JSON object in the answer");
		}
		JsonNode root = JSON.readTree(text.substring(start, end + 1));
		List<Suggestion> result = new ArrayList<>();
		for (JsonNode n : root.path("elements")) {
			String element = n.path("element").asText("");
			if (!element.isEmpty()) {
				result.add(new Suggestion(element, n.path("opaque").asBoolean(false), n.path("meaning").asText(""), n.path("confidence").asText("")));
			}
		}
		return result;
	}

	/** The configuration's meanings, in their order. */
	static Map<String, String> configured(Element xml) {
		Map<String, String> result = new LinkedHashMap<>();
		Element meanings = xml.getChild("meanings");
		if (meanings != null) {
			for (Element m : meanings.getChildren("meaning")) {
				String element = m.getAttributeValue("element", "").trim();
				if (!element.isEmpty() && !m.getTextNormalize().isEmpty()) {
					result.put(element, m.getTextNormalize());
				}
			}
		}
		return result;
	}

	/** The other attributes of a row, "name=value", shortened, internal ones left out. */
	static String context(List<String> header, List<String> row, int skip) {
		List<String> parts = new ArrayList<>();
		for (int i = 1; i < Math.min(header.size(), row.size()); i++) {
			String v = row.get(i);
			if (i == skip || blank(v) || header.get(i).startsWith("#")) {
				continue;
			}
			parts.add(header.get(i) + "=" + (v.length() > 40 ? v.substring(0, 39) + "…" : v));
			if (parts.size() == 4) {
				break;
			}
		}
		return String.join(", ", parts);
	}

	private Component sourceComponent(String name) {
		List<Component> found = em.createQuery("from Component c where c.project.id = :p and c.name = :n", Component.class)
				.setParameter("p", editor.getEntity().getProject().getId()).setParameter("n", name).getResultList();
		return found.stream().filter(c -> c.getdType() == ComponentTypes.EXTRACT || c.getdType() == ComponentTypes.TRANSFORM).findFirst().orElse(null);
	}

	private static String count(int n, String one, String many) {
		return n + " " + (n == 1 ? one : many);
	}

	private static boolean contains(String text, String needle) {
		return text != null && text.toLowerCase(Locale.ROOT).contains(needle);
	}

	private static boolean blank(String s) {
		return s == null || s.isBlank();
	}

	private static void info(String message) {
		FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(FacesMessage.SEVERITY_INFO, message, null));
	}

	private static void error(String message) {
		FacesContext.getCurrentInstance().addMessage(null, new FacesMessage(FacesMessage.SEVERITY_ERROR, message, null));
	}
}
