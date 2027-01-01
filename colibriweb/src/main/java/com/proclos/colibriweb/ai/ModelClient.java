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

package com.proclos.colibriweb.ai;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.enterprise.context.ApplicationScoped;

/**
 * The installation's one AI model (plan ai-mcp-integration §7.4, §7.6): an OpenAI-compatible chat-completions endpoint
 * (Ollama, vLLM, Open WebUI, or a cloud API offering that protocol), configured once for every colibri feature that
 * asks a model (the DimensionLoad's meaning suggestions so far). Off unless {@code colibri.ai.endpoint} and
 * {@code colibri.ai.model} are set. What is sent goes to that endpoint's operator: element names and attributes, never
 * cell values.
 */
@ApplicationScoped
public class ModelClient {

	private static final Logger log = LogManager.getLogger(ModelClient.class);
	private static final ObjectMapper JSON = new ObjectMapper();

	/** The base URL, the path /chat/completions is appended: e.g. http://localhost:11434/v1 (Ollama). */
	@ConfigProperty(name = "colibri.ai.endpoint")
	Optional<String> endpoint;

	@ConfigProperty(name = "colibri.ai.model")
	Optional<String> model;

	/** Sent as bearer token where set. */
	@ConfigProperty(name = "colibri.ai.api-key")
	Optional<String> apiKey;

	@ConfigProperty(name = "colibri.ai.timeout", defaultValue = "180")
	int timeoutSeconds;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

	public boolean isConfigured() {
		return endpoint.filter(s -> !s.isBlank()).isPresent() && model.filter(s -> !s.isBlank()).isPresent();
	}

	/** The model's name, for messages ("suggested by …"). */
	public String modelName() {
		return model.orElse("");
	}

	/**
	 * One question with a system prompt; the answer's text. With {@code json}, the model is asked for a JSON object
	 * (response_format), which most OpenAI-compatible servers honour.
	 */
	public String complete(String system, String user, boolean json) throws ModelException {
		if (!isConfigured()) {
			throw new ModelException("No AI model is configured on this installation (colibri.ai.endpoint, colibri.ai.model)");
		}
		try {
			Map<String, Object> body = new java.util.LinkedHashMap<>();
			body.put("model", model.get());
			body.put("messages", List.of(Map.of("role", "system", "content", system), Map.of("role", "user", "content", user)));
			body.put("temperature", 0.2);
			body.put("stream", false);
			if (json) {
				body.put("response_format", Map.of("type", "json_object"));
			}
			HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(endpoint.get().replaceAll("/+$", "") + "/chat/completions"))
					.timeout(Duration.ofSeconds(timeoutSeconds)).header("Content-Type", "application/json")
					.POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
			apiKey.filter(k -> !k.isBlank()).ifPresent(k -> request.header("Authorization", "Bearer " + k));
			long start = System.currentTimeMillis();
			HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() / 100 != 2) {
				String text = response.body() == null ? "" : response.body();
				throw new ModelException("The AI model answered HTTP " + response.statusCode() + ": " + text.substring(0, Math.min(300, text.length())));
			}
			JsonNode content = JSON.readTree(response.body()).path("choices").path(0).path("message").path("content");
			if (content.isMissingNode() || content.asText().isBlank()) {
				throw new ModelException("The AI model gave an empty answer");
			}
			log.info("AI model " + model.get() + " answered in " + (System.currentTimeMillis() - start) + " ms (" + user.length() + " characters asked)");
			return content.asText();
		} catch (ModelException e) {
			throw e;
		} catch (java.net.http.HttpTimeoutException e) {
			throw new ModelException("The AI model did not answer within " + timeoutSeconds + " s");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new ModelException("Interrupted while waiting for the AI model");
		} catch (Exception e) {
			throw new ModelException("The AI model could not be asked: " + e.getMessage());
		}
	}

	/** Why a model could not answer, in words for the user. */
	public static class ModelException extends Exception {
		private static final long serialVersionUID = 1L;

		public ModelException(String message) {
			super(message);
		}
	}
}
