package eu.dissco.core.datacitepublisher.web;

import eu.dissco.core.datacitepublisher.properties.DataCiteConnectionProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.time.Duration;

/**
 * Added this Pacer class to ensure we keep under the rate limit of DataCite We manage the
 * happy flow so that we can also lower the requests if the rate limit lowers For the
 * unhappy flow we have two flows: 1. A 429 (rate-limit) we pause all requests for a fixed
 * configurable time, as DataCite does not send a Retry-After header 2. On other 4XX and
 * 5XX we will continue but at a lower configurable pace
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
			var pause = properties.getRateLimitPause();
			log.warn("DataCite rate limit reached, pausing all DataCite requests for {} ms", pause.toMillis());
			deferAll(pause);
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

	private void deferAll(Duration pause) {
		synchronized (lock) {
			nextSlotNanos = Math.max(nextSlotNanos, System.nanoTime() + pause.toNanos());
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
