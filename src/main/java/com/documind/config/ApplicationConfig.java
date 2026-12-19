package com.documind.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ApplicationConfig {

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

	@Bean
	OpenAPI documindOpenApi() {
		return new OpenAPI().info(new Info().title("DocuMind API")
			.version("1.0")
			.description("Multi-agent document investigation: upload PDF/DOCX/TXT documents, then submit an "
					+ "investigation question. Four agents (Planner, Researcher, Analyst, Report Generator) "
					+ "produce an evidence-backed report with validated citations and an execution trace."));
	}

}
