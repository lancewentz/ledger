package com.lance.ledger;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.lance.ledger.auth.FakeGoogleIdentityClient;
import com.lance.ledger.auth.RecordingMailer;

/**
 * Test infrastructure shared by every integration test: a real PostgreSQL, a fake mail sender instead of SMTP, and a
 * fake Google client.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	/** Same image as docker-compose.yml so tests run against the PostgreSQL version we deploy. */
	@Bean
	@ServiceConnection
	PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));
	}

	/** Records emails instead of sending them (DESIGN.md §9), so tests can read activation and reset links. */
	@Bean
	@Primary
	RecordingMailer recordingMailer() {
		return new RecordingMailer();
	}

	/** Google sign-in without Google (DESIGN.md §9, v1.3): tests hand out codes for made-up Google accounts. */
	@Bean
	@Primary
	FakeGoogleIdentityClient fakeGoogleIdentityClient() {
		return new FakeGoogleIdentityClient();
	}

}
