package eu.dissco.core.datacitepublisher.web;

import eu.dissco.core.datacitepublisher.properties.DataCiteConnectionProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * Added this Pacer class to ensure we keep under the rate limit of DataCite We manage the
 * happy flow so that we can also lower the requests if the rate limit lowers For the
 * unhappy flow we have two flows:
 * 1. A 429 (rate-limit) we will check the Retry-After header and pause until we should be safe
 * 2. On other 4XX and 5XX we will continue but at a lower configurable pace
 */
@Slf4j
public class DataCiteRequestPacer implements ClientHttpRequestInterceptor {

	private final DataCiteConnectionProperties properties;

	private final long intervalNanos;

	private final Object lock = new Object();

	private long nextSlotNanos = System.nanoTime();

	public DataCiteRequestPacer(DataCiteConnectionProperties properties) {
		this.properties = properties;
		this.intervalNanos = Duration.ofSeconds(1).toNanos() / properties.getRequestsPerSecond();
	}

	@Override
	public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
			throws IOException {
		awaitSlot();
		var response = execution.execute(request, body);
		var status = response.getStatusCode();
		if (HttpStatus.TOO_MANY_REQUESTS.equals(status)) {
			var wait = retryAfter(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
			log.warn("DataCite rate limit reached, pausing all DataCite requests for {} ms", wait.toMillis());
			deferAll(wait);
		}
		else if (status.isError()) {
			sleep(properties.getErrorPause());
		}
		return response;
	}

	private void awaitSlot() throws InterruptedIOException {
		long waitNanos;
		synchronized (lock) {
			var now = System.nanoTime();
			var slot = Math.max(now, nextSlotNanos);
			nextSlotNanos = slot + intervalNanos;
			waitNanos = slot - now;
		}
		sleep(Duration.ofNanos(waitNanos));
	}

	private void deferAll(Duration wait) {
		synchronized (lock) {
			nextSlotNanos = Math.max(nextSlotNanos, System.nanoTime() + wait.toNanos());
		}
	}

	private Duration retryAfter(String headerValue) {
		var wait = parseRetryAfter(headerValue);
		if (wait == null || wait.isNegative()) {
			wait = properties.getErrorPause();
		}
		return wait.compareTo(properties.getMaxRetryAfter()) > 0 ? properties.getMaxRetryAfter() : wait;
	}

	private static Duration parseRetryAfter(String headerValue) {
		if (headerValue == null || headerValue.isBlank()) {
			return null;
		}
		var value = headerValue.trim();
		try {
			return Duration.ofSeconds(Long.parseLong(value));
		}
		catch (NumberFormatException _) {
			// Not delta-seconds, try HTTP-date
		}
		try {
			var date = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
			return Duration.between(Instant.now(), date);
		}
		catch (DateTimeParseException _) {
			log.warn("Unable to parse Retry-After header value: {}", value);
			return null;
		}
	}

	private static void sleep(Duration wait) throws InterruptedIOException {
		if (wait.isZero() || wait.isNegative()) {
			return;
		}
		try {
			Thread.sleep(wait);
		}
		catch (InterruptedException _) {
			Thread.currentThread().interrupt();
			throw new InterruptedIOException("Interrupted while pacing DataCite requests");
		}
	}

}
