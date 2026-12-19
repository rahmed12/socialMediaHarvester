package com.harvester.socialmediaharvester.client.recorded;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.http.HttpMethod;
import org.springframework.util.MultiValueMap;

/**
 * One row of the routing table: the requests a recording answers, by method, host and path, and the query
 * parameters that select it.
 *
 * @param address the host and path; a {@code {name}} stands for any one path segment
 * @param query the parameters that must be present, each matching its regular expression whole
 * @param absent the parameters that must be absent, such as the {@code pageToken} of a first page
 * @param recording the file under {@code platform-responses/}
 * @param status the status it is answered with
 */
record RecordedRoute(HttpMethod method, Pattern address, Map<String, Pattern> query, Set<String> absent,
		String recording, int status) {

	private static final Pattern SEGMENT = Pattern.compile("\\{[^}]+}");

	static RecordedRoute get(String address, String recording) {
		return answering(HttpMethod.GET, address, recording);
	}

	static RecordedRoute post(String address, String recording) {
		return answering(HttpMethod.POST, address, recording);
	}

	private static RecordedRoute answering(HttpMethod method, String address, String recording) {
		return new RecordedRoute(method, addressPattern(address), Map.of(), Set.of(), recording, 200);
	}

	/** Only when {@code parameter} is exactly {@code value}. */
	RecordedRoute where(String parameter, String value) {
		return whereMatches(parameter, Pattern.quote(value));
	}

	/** Only when {@code parameter} starts with {@code prefix}. */
	RecordedRoute whereStarts(String parameter, String prefix) {
		return whereMatches(parameter, Pattern.quote(prefix) + ".*");
	}

	/** Only when {@code parameter} is present, with any value. */
	RecordedRoute whereGiven(String parameter) {
		return whereMatches(parameter, ".*");
	}

	private RecordedRoute whereMatches(String parameter, String regex) {
		Map<String, Pattern> narrowed = new LinkedHashMap<>(query);
		narrowed.put(parameter, Pattern.compile(regex, Pattern.DOTALL));
		return new RecordedRoute(method, address, Map.copyOf(narrowed), absent, recording, status);
	}

	/** Only when {@code parameter} is absent. */
	RecordedRoute without(String parameter) {
		Set<String> narrowed = new LinkedHashSet<>(absent);
		narrowed.add(parameter);
		return new RecordedRoute(method, address, query, Set.copyOf(narrowed), recording, status);
	}

	/** Answered with {@code answerStatus}, as a recorded refusal is. */
	RecordedRoute withStatus(int answerStatus) {
		return new RecordedRoute(method, address, query, absent, recording, answerStatus);
	}

	/** @param parameters the request's query parameters, decoded */
	boolean answers(HttpMethod requestMethod, URI url, MultiValueMap<String, String> parameters) {
		return method.equals(requestMethod)
				&& address.matcher(url.getHost() + url.getRawPath()).matches()
				&& absent.stream().noneMatch(parameters::containsKey)
				&& query.entrySet().stream().allMatch(constraint -> matches(constraint, parameters));
	}

	private static boolean matches(Map.Entry<String, Pattern> constraint, MultiValueMap<String, String> parameters) {
		String value = parameters.getFirst(constraint.getKey());
		return value != null && constraint.getValue().matcher(value).matches();
	}

	private static Pattern addressPattern(String address) {
		StringBuilder regex = new StringBuilder();
		Matcher segment = SEGMENT.matcher(address);
		int literalStart = 0;
		while (segment.find()) {
			regex.append(Pattern.quote(address.substring(literalStart, segment.start()))).append("[^/]+");
			literalStart = segment.end();
		}
		regex.append(Pattern.quote(address.substring(literalStart)));
		return Pattern.compile(regex.toString());
	}
}
