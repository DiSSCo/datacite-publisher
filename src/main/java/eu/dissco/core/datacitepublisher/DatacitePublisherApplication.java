package eu.dissco.core.datacitepublisher;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.resilience.annotation.EnableResilientMethods;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@EnableResilientMethods
@SpringBootApplication
@ConfigurationPropertiesScan
public class DatacitePublisherApplication {

	public static void main(String[] args) {
		SpringApplication.run(DatacitePublisherApplication.class, args);
	}

}
