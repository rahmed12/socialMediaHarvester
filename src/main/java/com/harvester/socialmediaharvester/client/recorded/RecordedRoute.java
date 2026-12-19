package com.harvester.socialmediaharvester.client.recorded;

import java.net.URI;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.http.HttpMethod;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriTemplate;

/**
 * One row of the routing table: the requests a recording answers, by method, host and path, and the parameters,
 * in the query or a form body, that select it.
 *
 * @param address the host and path, a {@link UriTemplate} such as {@code graph.facebook.com/{version:v[0-9.]+}/me}
 * @param parameters the parameters that must be present, each matching its regular expression whole
 * @param absent the parameters that must be absent, such as the {@code pageToken} of a first page
 * @param recording the file under {@value Recordings#DIRECTORY}
 * @param status the status it is answered with
 */
record RecordedRoute(HttpMethod method, UriTemplate address, Map<String, Pattern> parameters, Set<String> absent,
		String recording, int status) {

	static RecordedRoute get(String address, String recording) {
		return answering(HttpMethod.GET, address, recording);
	}

	static RecordedRoute post(String address, String recording) {
		return answering(HttpMethod.POST, address, recording);
	}

	private static RecordedRoute answering(HttpMethod method, String address, String recording) {
		return new RecordedRoute(method, new UriTemplate(address), Map.of(), Set.of(), recording, 200);
	}

	RecordedRoute where(String parameter, String... values) {
		return whereMatches(parameter, Arrays.stream(values).map(Pattern::quote).collect(Collectors.joining("|")));
	}

	RecordedRoute whereStarts(String parameter, String prefix) {
		return whereMatches(parameter, Pattern.quote(prefix) + ".*");
	}

	private RecordedRoute whereMatches(String parameter, String regex) {
		Map<String, Pattern> narrowed = new LinkedHashMap<>(parameters);
		narrowed.put(parameter, Pattern.compile(regex, Pattern.DOTALL));
		return new RecordedRoute(method, address, Map.copyOf(narrowed), absent, recording, status);
	}

	RecordedRoute without(String parameter) {
		Set<String> narrowed = new LinkedHashSet<>(absent);
		narrowed.add(parameter);
		return new RecordedRoute(method, address, parameters, Set.copyOf(narrowed), recording, status);
	}

	/** Answered with {@code answerStatus}, as a recorded refusal is. */
	RecordedRoute withStatus(int answerStatus) {
		return new RecordedRoute(method, address, parameters, absent, recording, answerStatus);
	}

	/** @param requestParameters the request's query parameters and form fields, decoded */
	boolean answers(HttpMethod requestMethod, URI url, MultiValueMap<String, String> requestParameters) {
		return method.equals(requestMethod)
				&& address.matches(url.getHost() + url.getRawPath())
				&& absent.stream().noneMatch(requestParameters::containsKey)
				&& parameters.entrySet().stream().allMatch(constraint -> matches(constraint, requestParameters));
	}

	private static boolean matches(Map.Entry<String, Pattern> constraint, MultiValueMap<String, String> parameters) {
		String value = parameters.getFirst(constraint.getKey());
		return value != null && constraint.getValue().matcher(value).matches();
	}
}
