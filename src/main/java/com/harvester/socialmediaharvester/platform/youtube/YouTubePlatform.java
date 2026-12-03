package com.harvester.socialmediaharvester.platform.youtube;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientException;

import com.harvester.socialmediaharvester.client.Platform;
import com.harvester.socialmediaharvester.client.PlatformLogin;
import com.harvester.socialmediaharvester.exception.PlatformCallFailedException;

import reactor.core.publisher.Mono;

/** The YouTube plug-in: Handles are resolved through the Data API v3 with the API key (a System Credential). */
@Component
public class YouTubePlatform implements Platform {

	static final String DISPLAY_NAME = "YouTube";
	private static final String API_KEY_HEADER = "X-goog-api-key";

	private final YouTubeSettings settings;
	private final WebClient dataApi;
	private final YouTubeLogin login;

	public YouTubePlatform(YouTubeSettings settings, WebClient.Builder webClients, YouTubeLogin login) {
		this.settings = settings;
		this.dataApi = webClients.clone().baseUrl(settings.baseUrl()).build();
		this.login = login;
	}

	@Override
	public String key() {
		return "youtube";
	}

	@Override
	public String displayName() {
		return DISPLAY_NAME;
	}

	@Override
	public boolean enabled() {
		return settings.enabled();
	}

	/** Connect YouTube. */
	@Override
	public Optional<PlatformLogin> login() {
		return Optional.of(login);
	}

	/** {@code channels.list?forHandle}, 1 unit; YouTube accepts the name with or without its {@code @}. */
	@Override
	public Mono<String> lookUpAccountId(String handleName) {
		return dataApi.get()
				.uri(uri -> uri.path("/channels").queryParam("part", "id").queryParam("forHandle", "{name}")
						.build(handleName))
				.header(API_KEY_HEADER, settings.apiKey().reveal())
				.retrieve()
				.bodyToMono(ChannelListResponse.class)
				.onErrorMap(WebClientException.class, failure -> new PlatformCallFailedException(DISPLAY_NAME, failure))
				.flatMap(response -> Mono.justOrEmpty(response.firstChannelId()));
	}

	/** The part of a {@code channels.list} answer the lookup reads; {@code items} is absent when nothing matched. */
	record ChannelListResponse(List<Channel> items) {

		String firstChannelId() {
			return items == null || items.isEmpty() ? null : items.getFirst().id();
		}
	}

	record Channel(String id) {
	}
}
