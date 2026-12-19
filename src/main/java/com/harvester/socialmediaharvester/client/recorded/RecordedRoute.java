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

record RecordedRoute(HttpMethod method, UriTemplate hostAndPath, Map<String, Pattern> requiredParameters,
		Set<String> absentParameters, String recording, int status) {

	static RecordedRoute get(String hostAndPath, String recording) {
		return answering(HttpMethod.GET, hostAndPath, recording);
	}

	static RecordedRoute post(String hostAndPath, String recording) {
		return answering(HttpMethod.POST, hostAndPath, recording);
	}

	private static RecordedRoute answering(HttpMethod method, String hostAndPath, String recording) {
		return new RecordedRoute(method, new UriTemplate(hostAndPath), Map.of(), Set.of(), recording, 200);
	}

	RecordedRoute where(String parameter, String... values) {
		return whereMatches(parameter, Arrays.stream(values).map(Pattern::quote).collect(Collectors.joining("|")));
	}

	RecordedRoute whereStarts(String parameter, String prefix) {
		return whereMatches(parameter, Pattern.quote(prefix) + ".*");
	}

	private RecordedRoute whereMatches(String parameter, String regex) {
		Map<String, Pattern> narrowed = new LinkedHashMap<>(requiredParameters);
		narrowed.put(parameter, Pattern.compile(regex, Pattern.DOTALL));
		return new RecordedRoute(method, hostAndPath, Map.copyOf(narrowed), absentParameters, recording, status);
	}

	RecordedRoute without(String parameter) {
		Set<String> narrowed = new LinkedHashSet<>(absentParameters);
		narrowed.add(parameter);
		return new RecordedRoute(method, hostAndPath, requiredParameters, Set.copyOf(narrowed), recording, status);
	}

	RecordedRoute withStatus(int answerStatus) {
		return new RecordedRoute(method, hostAndPath, requiredParameters, absentParameters, recording, answerStatus);
	}

	boolean answers(HttpMethod requestMethod, URI url, MultiValueMap<String, String> decodedQueryAndForm) {
		return method.equals(requestMethod)
				&& hostAndPath.matches(url.getHost() + url.getRawPath())
				&& absentParameters.stream().noneMatch(decodedQueryAndForm::containsKey)
				&& requiredParameters.entrySet().stream()
						.allMatch(constraint -> matches(constraint, decodedQueryAndForm));
	}

	private static boolean matches(Map.Entry<String, Pattern> constraint, MultiValueMap<String, String> parameters) {
		String value = parameters.getFirst(constraint.getKey());
		return value != null && constraint.getValue().matcher(value).matches();
	}
}
