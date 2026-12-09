package eu.dissco.core.datacitepublisher.web;

import eu.dissco.core.datacitepublisher.properties.DataCiteConnectionProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.stream.Stream;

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
		properties.setMaxRetryAfter(Duration.ofMillis(400));
	}

	@Test
	void testRequestsAreSpaced() throws IOException {
		// Given
		var pacer = new DataCiteRequestPacer(properties);
		given(execution.execute(request, BODY)).willReturn(response);
		given(response.getStatusCode()).willReturn(HttpStatus.OK);

		// When
		var start = System.nanoTime();
		for (int i = 0; i < 3; i++) {
			pacer.intercept(request, BODY, execution);
		}
		var elapsed = Duration.ofNanos(System.nanoTime() - start);

		// Then
		then(execution).should(times(3)).execute(request, BODY);
		assertThat(elapsed).isGreaterThanOrEqualTo(Duration.ofMillis(100));
	}

	@Test
	void testRateLimitDefersNextRequestCappedAtMaxRetryAfter() throws IOException {
		// Given
		var pacer = new DataCiteRequestPacer(properties);
		var headers = new HttpHeaders();
		headers.set(HttpHeaders.RETRY_AFTER, "3600");
		given(execution.execute(request, BODY)).willReturn(response);
		given(response.getStatusCode()).willReturn(HttpStatus.TOO_MANY_REQUESTS, HttpStatus.OK);
		given(response.getHeaders()).willReturn(headers);
		pacer.intercept(request, BODY, execution);

		// When
		var start = System.nanoTime();
		pacer.intercept(request, BODY, execution);
		var elapsed = Duration.ofNanos(System.nanoTime() - start);

		// Then
		then(execution).should(times(2)).execute(request, BODY);
		assertThat(elapsed).isGreaterThanOrEqualTo(Duration.ofMillis(350)).isLessThan(Duration.ofSeconds(2));
	}

	@Test
	void testErrorResponsePausesCallingThread() throws IOException {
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
		assertThat(elapsed).isGreaterThanOrEqualTo(Duration.ofMillis(200));
	}
	
	private static Stream<Arguments> retryAfterValues() {
		return Stream.of(
				Arguments.of("HTTP-date 60 s ahead is capped at maxRetryAfter",
						DateTimeFormatter.RFC_1123_DATE_TIME.format(ZonedDateTime.now().plusSeconds(60)),
						Duration.ofMillis(400)),
				Arguments.of("invalid value falls back to errorPause", "soon", Duration.ofMillis(200)),
				Arguments.of("missing header falls back to errorPause", null, Duration.ofMillis(200)));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("retryAfterValues")
	void testRetryAfter(String description, String retryAfter, Duration expectedWait) throws IOException {
		// When
		var elapsed = waitAfterRateLimit(retryAfter);

		// Then
		assertThat(elapsed).isGreaterThanOrEqualTo(expectedWait.minusMillis(50))
			.isLessThan(expectedWait.plusMillis(150));
	}


	private Duration waitAfterRateLimit(String retryAfter) throws IOException {
		var pacer = new DataCiteRequestPacer(properties);
		var headers = new HttpHeaders();
		if (retryAfter != null) {
			headers.set(HttpHeaders.RETRY_AFTER, retryAfter);
		}
		given(execution.execute(request, BODY)).willReturn(response);
		given(response.getStatusCode()).willReturn(HttpStatus.TOO_MANY_REQUESTS, HttpStatus.OK);
		given(response.getHeaders()).willReturn(headers);
		pacer.intercept(request, BODY, execution);

		var start = System.nanoTime();
		pacer.intercept(request, BODY, execution);
		return Duration.ofNanos(System.nanoTime() - start);
	}

}
