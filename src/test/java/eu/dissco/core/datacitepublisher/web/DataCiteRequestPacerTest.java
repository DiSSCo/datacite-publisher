package eu.dissco.core.datacitepublisher.web;

import eu.dissco.core.datacitepublisher.properties.DataCiteConnectionProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.times;

@ExtendWith(MockitoExtension.class)
class DataCiteRequestPacerTest {

	private static final byte[] BODY = new byte[0];

	@Mock
	private HttpRequest request;

	@Mock
	private ClientHttpRequestExecution execution;

	@Mock
	private ClientHttpResponse response;

	private DataCiteConnectionProperties properties;

	@BeforeEach
	void init() {
		properties = new DataCiteConnectionProperties();
		properties.setRequestsPerSecond(20);
		properties.setErrorPause(Duration.ofMillis(200));
		properties.setRateLimitPause(Duration.ofMillis(400));
	}

	@Test
	void testRequestsAreSpaced() throws IOException {
		// Given
		var expectedIterations = 3;
		var interval = Duration.ofSeconds(1).dividedBy(properties.getRequestsPerSecond());
		// The first request is sent immediately, only the following requests have to wait
		var expectedWait = interval.multipliedBy(expectedIterations - 1);
		var pacer = new DataCiteRequestPacer(properties);
		given(execution.execute(request, BODY)).willReturn(response);
		given(response.getStatusCode()).willReturn(HttpStatus.OK);

		// When
		var start = System.nanoTime();
		for (int i = 0; i < expectedIterations; i++) {
			pacer.intercept(request, BODY, execution);
		}
		var elapsed = Duration.ofNanos(System.nanoTime() - start);

		// Then
		then(execution).should(times(expectedIterations)).execute(request, BODY);
		assertThat(elapsed).isGreaterThanOrEqualTo(expectedWait);
	}

	@Test
	void testRateLimitPause() throws IOException {
		// Given
		var pacer = new DataCiteRequestPacer(properties);
		given(execution.execute(request, BODY)).willReturn(response);
		given(response.getStatusCode()).willReturn(HttpStatus.TOO_MANY_REQUESTS, HttpStatus.OK);

		// When
		var start = System.nanoTime();
		// First request hits the rate limit, so the second one has to wait
		pacer.intercept(request, BODY, execution);
		pacer.intercept(request, BODY, execution);
		var elapsed = Duration.ofNanos(System.nanoTime() - start);

		// Then
		then(execution).should(times(2)).execute(request, BODY);
		assertThat(elapsed).isGreaterThanOrEqualTo(properties.getRateLimitPause());
	}

	@Test
	void testErrorPause() throws IOException {
		// Given
		var pacer = new DataCiteRequestPacer(properties);
		given(execution.execute(request, BODY)).willReturn(response);
		given(response.getStatusCode()).willReturn(HttpStatus.UNPROCESSABLE_CONTENT);

		// When
		var start = System.nanoTime();
		var result = pacer.intercept(request, BODY, execution);
		var elapsed = Duration.ofNanos(System.nanoTime() - start);

		// Then
		assertThat(result).isSameAs(response);
		assertThat(elapsed).isGreaterThanOrEqualTo(properties.getErrorPause());
	}

}
