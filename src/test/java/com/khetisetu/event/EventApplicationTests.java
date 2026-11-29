package com.khetisetu.event;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// Without an active profile, this ran against whatever application.properties happened to be
// on disk -- which only ever existed on a developer's own machine (it's gitignored, so CI never
// had one at all) and never actually exercised anything. "test" + an embedded Mongo and Kafka,
// same as NotificationIntegrationTest, is what a full-context smoke test actually needs: this
// loads every bean, including every @KafkaListener across the app, so all four of their topics
// have to exist on the embedded broker, not just the one NotificationIntegrationTest mocks around.
@SpringBootTest
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 1, topics = { "agnexus-queries", "notification-requests", "notifications", "user-activity-analytics" })
class EventApplicationTests {

	private static de.flapdoodle.embed.mongo.transitions.RunningMongodProcess mongodProcess;

	@DynamicPropertySource
	static void setMongoProperties(DynamicPropertyRegistry registry) {
		mongodProcess = de.flapdoodle.embed.mongo.transitions.Mongod.instance()
				.start(de.flapdoodle.embed.mongo.distribution.Version.Main.V6_0)
				.current();
		int port = mongodProcess.getServerAddress().getPort();
		registry.add("spring.data.mongodb.uri", () -> "mongodb://localhost:" + port + "/test");
		// LogsMongoConfig wires a second Mongo connection (no default, unlike most
		// @Value properties here) -- same embedded instance, separate database name
		// is enough for a context-loads check; it doesn't need a second mongod.
		registry.add("spring.data.mongodb.logs.uri", () -> "mongodb://localhost:" + port + "/test_logs");
		registry.add("spring.data.mongodb.logs.database", () -> "test_logs");
	}

	@AfterAll
	static void stopMongo() {
		if (mongodProcess != null) {
			mongodProcess.stop();
		}
	}

	@Test
	void contextLoads() {
	}

}
