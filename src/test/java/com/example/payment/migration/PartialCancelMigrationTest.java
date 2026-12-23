package com.example.payment.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * 부분 취소 마이그레이션(V5 백필, V6 제약)을 실제 PostgreSQL에서 검증한다.
 * 테스트마다 다른 스키마를 써서 마이그레이션을 처음부터 적용한다.
 */
@Testcontainers
class PartialCancelMigrationTest {

	@Container
	static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

	private static Flyway flyway(String schema, String target) {
		return Flyway.configure()
				.dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
				.schemas(schema)
				.locations("classpath:db/migration")
				.target(target)
				.load();
	}

	private static Connection connect(String schema) throws SQLException {
		Connection connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(),
				postgres.getPassword());
		connection.setSchema(schema);
		return connection;
	}

	private static long queryLong(Statement statement, String sql) throws SQLException {
		try (ResultSet rs = statement.executeQuery(sql)) {
			assertThat(rs.next()).isTrue();
			return rs.getLong(1);
		}
	}

	@Test
	void v5BackfillsCanceledAmountAndHistoryAmount() throws Exception {
		String schema = "backfill";
		flyway(schema, "4").migrate();
		try (Connection connection = connect(schema); Statement statement = connection.createStatement()) {
			statement.executeUpdate("""
					INSERT INTO payment (order_id, amount, currency, status) VALUES
					    ('canceled', 5000, 'KRW', 'CANCELED'),
					    ('approved', 3000, 'KRW', 'APPROVED'),
					    ('ready', 1000, 'KRW', 'READY')
					""");
			statement.executeUpdate("""
					INSERT INTO payment_history (payment_id, event, from_status, to_status)
					SELECT id, 'CANCELED', 'APPROVED', 'CANCELED' FROM payment WHERE order_id = 'canceled'
					""");
		}

		flyway(schema, "latest").migrate();

		try (Connection connection = connect(schema); Statement statement = connection.createStatement()) {
			assertThat(queryLong(statement, "SELECT canceled_amount FROM payment WHERE order_id = 'canceled'"))
					.isEqualTo(5_000L);
			assertThat(queryLong(statement, "SELECT canceled_amount FROM payment WHERE order_id = 'approved'"))
					.isZero();
			assertThat(queryLong(statement, "SELECT canceled_amount FROM payment WHERE order_id = 'ready'"))
					.isZero();
			assertThat(queryLong(statement, """
					SELECT h.amount FROM payment_history h JOIN payment p ON p.id = h.payment_id
					WHERE p.order_id = 'canceled'
					""")).isEqualTo(5_000L);
		}
	}

	@Test
	void v6RejectsStatusThatDoesNotMatchCanceledAmount() throws Exception {
		String schema = "status_check";
		flyway(schema, "latest").migrate();
		try (Connection connection = connect(schema); Statement statement = connection.createStatement()) {
			String insert = "INSERT INTO payment (order_id, amount, currency, status, canceled_amount) VALUES ";

			assertThatCode(() -> statement.executeUpdate(insert + "('ok-1', 1000, 'KRW', 'APPROVED', 0)"))
					.doesNotThrowAnyException();
			assertThatCode(() -> statement.executeUpdate(insert + "('ok-2', 1000, 'KRW', 'PARTIALLY_CANCELED', 400)"))
					.doesNotThrowAnyException();
			assertThatCode(() -> statement.executeUpdate(insert + "('ok-3', 1000, 'KRW', 'CANCELED', 1000)"))
					.doesNotThrowAnyException();

			assertThatThrownBy(() -> statement.executeUpdate(insert + "('bad-1', 1000, 'KRW', 'CANCELED', 400)"))
					.isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate(insert + "('bad-2', 1000, 'KRW', 'PARTIALLY_CANCELED', 0)"))
					.isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate(insert + "('bad-3', 1000, 'KRW', 'PARTIALLY_CANCELED', 1000)"))
					.isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate(insert + "('bad-4', 1000, 'KRW', 'APPROVED', 100)"))
					.isInstanceOf(SQLException.class);
			assertThatThrownBy(() -> statement.executeUpdate(insert + "('bad-5', 1000, 'KRW', 'READY', 100)"))
					.isInstanceOf(SQLException.class);
		}
	}

}
