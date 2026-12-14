package eu.dissco.core.datacitepublisher.properties;

import eu.dissco.core.datacitepublisher.Profiles;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.validation.annotation.Validated;

@Data
@Validated
@ConfigurationProperties("datacite")
@Profile({ Profiles.PUBLISH, Profiles.WEB })
public class DataCiteConnectionProperties {

	@NotBlank
	private String repositoryId;

	@NotBlank
	private String password;

	@NotBlank
	private String endpoint;

	@Positive
	private int requestsPerSecond = 8;

	@NotNull
	private Duration errorPause = Duration.ofSeconds(1);

	@NotNull
	private Duration rateLimitPause = Duration.ofMinutes(2);

}
