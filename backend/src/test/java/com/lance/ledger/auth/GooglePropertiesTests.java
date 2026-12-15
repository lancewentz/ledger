package com.lance.ledger.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.List;

import org.junit.jupiter.api.Test;

class GooglePropertiesTests {

	private static final URI ANY = URI.create("https://example.test");

	@Test
	void onOnlyWithBothIdAndSecret() {
		assertThat(properties(null, null).enabled()).isFalse();
		assertThat(properties("", " ").enabled()).isFalse();
		assertThat(properties("id", "secret").enabled()).isTrue();
	}

	@Test
	void oneWithoutTheOtherFailsStartup() {
		assertThatThrownBy(() -> properties("id", "")).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("LEDGER_GOOGLE_CLIENT_SECRET");
		assertThatThrownBy(() -> properties(null, "secret")).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void toStringNeverShowsTheSecret() {
		assertThat(properties("id", "top-secret").toString()).contains("id").doesNotContain("top-secret");
	}

	private static GoogleProperties properties(String id, String secret) {
		return new GoogleProperties(id, secret, ANY, ANY, ANY, List.of("https://accounts.google.com"));
	}

}
