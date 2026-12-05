package com.harvester.socialmediaharvester.support;

import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A session with a running app over real HTTP, signed in through the sign-in form and sending the session's CSRF
 * token with every change, as the React app does: for setting up data in an app started outside the test, such as
 * {@link AppFromJar}. Blocking, on the JUnit thread.
 */
public final class ApiSession {

	private static final Pattern HIDDEN_CSRF = Pattern.compile("name=\"([^\"]+)\" value=\"([^\"]+)\"");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final HttpClient client;
	private final String baseUrl;
	private final String csrfHeader;
	private final String csrfToken;

	private ApiSession(HttpClient client, String baseUrl, String csrfHeader, String csrfToken) {
		this.client = client;
		this.baseUrl = baseUrl;
		this.csrfHeader = csrfHeader;
		this.csrfToken = csrfToken;
	}

	public static ApiSession signIn(String baseUrl, String email, String password) {
		HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager())
				.followRedirects(HttpClient.Redirect.NEVER).build();
		Matcher formToken = HIDDEN_CSRF.matcher(send(client, HttpRequest.newBuilder(URI.create(baseUrl + "/login"))
				.GET().build(), 200).body());
		if (!formToken.find()) {
			throw new IllegalStateException("The sign-in form has no CSRF token");
		}
		String form = field(formToken.group(1), formToken.group(2)) + "&" + field("username", email) + "&"
				+ field("password", password);
		HttpResponse<String> signedIn = send(client, HttpRequest.newBuilder(URI.create(baseUrl + "/login"))
				.header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString(form)).build(), 302);
		if (!"/".equals(signedIn.headers().firstValue("Location").orElse(""))) {
			throw new IllegalStateException("Sign-in as " + email + " failed");
		}
		JsonNode csrf = JSON.readTree(send(client, HttpRequest.newBuilder(URI.create(baseUrl + "/api/csrf")).GET()
				.build(), 200).body());
		return new ApiSession(client, baseUrl, csrf.get("headerName").stringValue(), csrf.get("token").stringValue());
	}

	public JsonNode get(String path) {
		return JSON.readTree(send(client, request(path).GET().build(), 200).body());
	}

	/** Posts {@code body} as JSON and expects {@code 201 Created}. */
	public JsonNode create(String path, Object body) {
		return post(path, body, 201);
	}

	/** Posts {@code body} as JSON and expects this status. */
	public JsonNode post(String path, Object body, int expectedStatus) {
		return JSON.readTree(send(client, request(path).header(csrfHeader, csrfToken)
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body))).build(), expectedStatus)
				.body());
	}

	private HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(URI.create(baseUrl + path)).header("Accept", "application/json");
	}

	private static HttpResponse<String> send(HttpClient client, HttpRequest request, int expectedStatus) {
		try {
			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != expectedStatus) {
				throw new IllegalStateException(request.method() + " " + request.uri().getPath() + " answered "
						+ response.statusCode() + ", not " + expectedStatus + ": " + response.body());
			}
			return response;
		}
		catch (IOException failure) {
			throw new IllegalStateException(request.method() + " " + request.uri().getPath() + " failed", failure);
		}
		catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted calling " + request.uri().getPath(), interrupted);
		}
	}

	private static String field(String name, String value) {
		return URLEncoder.encode(name, StandardCharsets.UTF_8) + "=" + URLEncoder.encode(value, StandardCharsets.UTF_8);
	}
}
