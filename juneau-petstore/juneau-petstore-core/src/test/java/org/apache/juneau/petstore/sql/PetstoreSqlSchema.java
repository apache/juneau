/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.juneau.petstore.sql;

import static org.apache.juneau.commons.beanquery.SearchType.*;

import java.sql.*;
import java.time.*;

import org.apache.juneau.beanquery.postgres.*;
import org.apache.juneau.beanquery.sql.*;
import org.apache.juneau.petstore.dto.*;
import org.apache.juneau.petstore.service.*;

/**
 * H2 tables holding a copy of a seeded {@link PetStore}, and the SQL query contexts over them.
 *
 * <h2 class='section'>Example:</h2>
 * <p class='bjava'>
 * 	<jk>var</jk> <jv>schema</jv> = PetstoreSqlSchema.<jsm>load</jsm>(<js>"jdbc:h2:mem:petstore;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"</js>, <jv>store</jv>);
 * 	<jk>try</jk> (<jk>var</jk> <jv>s</jv> = <jv>schema</jv>.pets().getSession()) {
 * 		<jk>var</jk> <jv>page</jv> = DataTablesQuery.<jsm>run</jsm>(<jv>request</jv>, <jv>s</jv>);
 * 	}
 * </p>
 */
@SuppressWarnings({
	"resource" // connect() returns a Connection owned by the caller (closed via try-with-resources); Eclipse JDT @Owning warning is by design.
})
public final class PetstoreSqlSchema {

	private final String url;

	private PetstoreSqlSchema(String url) {
		this.url = url;
	}

	/**
	 * Creates the tables and copies every pet, account, contact, deal, deal line, activity and audit row from the store.
	 *
	 * @param url The H2 URL; must keep the database open between connections ({@code DB_CLOSE_DELAY=-1}).
	 * @param store The seeded store.
	 * @return The schema.
	 * @throws SQLException On a DDL or insert failure.
	 */
	public static PetstoreSqlSchema load(String url, PetStore store) throws SQLException {
		try (var c = DriverManager.getConnection(url); var s = c.createStatement()) {
			s.execute("CREATE TABLE \"pet\" (\"id\" BIGINT PRIMARY KEY, \"name\" VARCHAR(200), \"species\" VARCHAR(20), \"price\" REAL, \"status\" VARCHAR(20), \"stock\" INTEGER)");
			s.execute("CREATE TABLE \"audit\" (\"id\" BIGINT PRIMARY KEY, \"at\" TIMESTAMP WITH TIME ZONE, \"actor\" VARCHAR(200), \"action\" VARCHAR(50), \"entity\" VARCHAR(50), \"entityId\" VARCHAR(50), \"detail\" VARCHAR(2000))");
			s.execute("CREATE TABLE \"account\" (\"id\" BIGINT PRIMARY KEY, \"name\" VARCHAR(200), \"industry\" VARCHAR(30), \"tier\" VARCHAR(20), \"city\" VARCHAR(100), \"region\" VARCHAR(50), \"owner\" VARCHAR(100), \"status\" VARCHAR(20), \"annualRevenue\" DOUBLE PRECISION, \"createdAt\" TIMESTAMP WITH TIME ZONE, \"lastActivityAt\" TIMESTAMP WITH TIME ZONE)");
			s.execute("CREATE TABLE \"contact\" (\"id\" BIGINT PRIMARY KEY, \"accountId\" BIGINT, \"firstName\" VARCHAR(100), \"lastName\" VARCHAR(100), \"title\" VARCHAR(100), \"email\" VARCHAR(200), \"phone\" VARCHAR(50), \"primary\" BOOLEAN, \"owner\" VARCHAR(100), \"status\" VARCHAR(20), \"lastContactedAt\" TIMESTAMP WITH TIME ZONE)");
			s.execute("CREATE TABLE \"deal\" (\"id\" BIGINT PRIMARY KEY, \"accountId\" BIGINT, \"contactId\" BIGINT, \"name\" VARCHAR(200), \"stage\" VARCHAR(20), \"amount\" DOUBLE PRECISION, \"lineCount\" INTEGER, \"probability\" INTEGER, \"pendingApprovals\" INTEGER, \"expectedClose\" DATE, \"owner\" VARCHAR(100), \"priority\" BOOLEAN, \"lostReason\" VARCHAR(500), \"createdAt\" TIMESTAMP WITH TIME ZONE, \"stageChangedAt\" TIMESTAMP WITH TIME ZONE)");
			s.execute("CREATE TABLE \"deal_line\" (\"id\" BIGINT PRIMARY KEY, \"dealId\" BIGINT, \"petId\" BIGINT, \"quantity\" INTEGER, \"unitPrice\" DOUBLE PRECISION, \"discountPct\" DOUBLE PRECISION, \"discountApproved\" BOOLEAN, \"approvedBy\" VARCHAR(100), \"lineTotal\" DOUBLE PRECISION)");
			s.execute("CREATE TABLE \"activity\" (\"id\" BIGINT PRIMARY KEY, \"kind\" VARCHAR(20), \"subject\" VARCHAR(500), \"body\" VARCHAR(4000), \"at\" TIMESTAMP WITH TIME ZONE, \"actor\" VARCHAR(100), \"accountId\" BIGINT, \"contactId\" BIGINT, \"dealId\" BIGINT, \"dueAt\" TIMESTAMP WITH TIME ZONE, \"done\" BOOLEAN)");
			try (var p = c.prepareStatement("INSERT INTO \"pet\" VALUES (?, ?, ?, ?, ?, ?)")) {
				for (var x : store.getPets()) {
					p.setLong(1, x.getId());
					p.setString(2, x.getName());
					p.setString(3, x.getSpecies() == null ? null : x.getSpecies().name());
					p.setFloat(4, x.getPrice());
					p.setString(5, x.getStatus() == null ? null : x.getStatus().name());
					p.setInt(6, x.getStock());
					p.addBatch();
				}
				p.executeBatch();
			}
			try (var p = c.prepareStatement("INSERT INTO \"account\" VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
				for (var x : store.getAccounts()) {
					p.setLong(1, x.getId());
					p.setString(2, x.getName());
					p.setString(3, name(x.getIndustry()));
					p.setString(4, name(x.getTier()));
					p.setString(5, x.getCity());
					p.setString(6, x.getRegion());
					p.setString(7, x.getOwner());
					p.setString(8, name(x.getStatus()));
					p.setDouble(9, x.getAnnualRevenue());
					p.setObject(10, utc(x.getCreatedAt()));
					p.setObject(11, utc(x.getLastActivityAt()));
					p.addBatch();
				}
				p.executeBatch();
			}
			try (var p = c.prepareStatement("INSERT INTO \"contact\" VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
				for (var x : store.getContacts()) {
					p.setLong(1, x.getId());
					p.setLong(2, x.getAccountId());
					p.setString(3, x.getFirstName());
					p.setString(4, x.getLastName());
					p.setString(5, x.getTitle());
					p.setString(6, x.getEmail());
					p.setString(7, x.getPhone());
					p.setBoolean(8, x.isPrimary());
					p.setString(9, x.getOwner());
					p.setString(10, name(x.getStatus()));
					p.setObject(11, utc(x.getLastContactedAt()));
					p.addBatch();
				}
				p.executeBatch();
			}
			try (var p = c.prepareStatement("INSERT INTO \"deal\" VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
				for (var x : store.getDeals()) {
					p.setLong(1, x.getId());
					p.setLong(2, x.getAccountId());
					p.setLong(3, x.getContactId());
					p.setString(4, x.getName());
					p.setString(5, name(x.getStage()));
					p.setDouble(6, x.getAmount());
					p.setInt(7, x.getLineCount());
					p.setInt(8, x.getProbability());
					p.setInt(9, x.getPendingApprovals());
					p.setObject(10, x.getExpectedClose());
					p.setString(11, x.getOwner());
					p.setBoolean(12, x.isPriority());
					p.setString(13, x.getLostReason());
					p.setObject(14, utc(x.getCreatedAt()));
					p.setObject(15, utc(x.getStageChangedAt()));
					p.addBatch();
				}
				p.executeBatch();
			}
			try (var p = c.prepareStatement("INSERT INTO \"deal_line\" VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
				for (var x : store.getDealLines()) {
					p.setLong(1, x.getId());
					p.setLong(2, x.getDealId());
					p.setLong(3, x.getPetId());
					p.setInt(4, x.getQuantity());
					p.setDouble(5, x.getUnitPrice());
					p.setDouble(6, x.getDiscountPct());
					p.setBoolean(7, x.isDiscountApproved());
					p.setString(8, x.getApprovedBy());
					p.setDouble(9, x.getLineTotal());
					p.addBatch();
				}
				p.executeBatch();
			}
			try (var p = c.prepareStatement("INSERT INTO \"activity\" VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
				for (var x : store.getActivities()) {
					p.setLong(1, x.getId());
					p.setString(2, name(x.getKind()));
					p.setString(3, x.getSubject());
					p.setString(4, x.getBody());
					p.setObject(5, utc(x.getAt()));
					p.setString(6, x.getActor());
					p.setLong(7, x.getAccountId());
					p.setObject(8, x.getContactId());
					p.setObject(9, x.getDealId());
					p.setObject(10, utc(x.getDueAt()));
					p.setBoolean(11, x.isDone());
					p.addBatch();
				}
				p.executeBatch();
			}
			try (var p = c.prepareStatement("INSERT INTO \"audit\" VALUES (?, ?, ?, ?, ?, ?, ?)")) {
				for (var x : store.getAudit()) {
					p.setLong(1, x.getId());
					p.setObject(2, x.getAt().atOffset(ZoneOffset.UTC));
					p.setString(3, x.getActor());
					p.setString(4, x.getAction());
					p.setString(5, x.getEntity());
					p.setString(6, x.getEntityId());
					p.setString(7, x.getDetail());
					p.addBatch();
				}
				p.executeBatch();
			}
		}
		return new PetstoreSqlSchema(url);
	}

	private static String name(Enum<?> value) {
		return value == null ? null : value.name();
	}

	private static OffsetDateTime utc(Instant value) {
		return value == null ? null : value.atOffset(ZoneOffset.UTC);
	}

	/**
	 * Runs a query that returns one numeric value.
	 *
	 * @param sql The query; its first column of the first row is read.
	 * @return The value, or 0 if the query returns no row or a null.
	 * @throws SQLException On a query failure.
	 */
	public double scalar(String sql) throws SQLException {
		try (var c = connect(); var st = c.createStatement(); var rs = st.executeQuery(sql)) {
			return rs.next() ? rs.getDouble(1) : 0;
		}
	}

	private Connection connect() {
		try {
			return DriverManager.getConnection(url);
		} catch (SQLException e) {
			throw new IllegalStateException("Cannot connect to '" + url + "'", e);
		}
	}

	/** @return A query context over the {@code pet} table, with the same columns as {@code PetStore.PET_QUERY}. */
	public SqlBeanQueryContext<Pet> pets() {
		return SqlBeanQueryContext.create(Pet.class)
			.dialect(PostgresDialect.INSTANCE)
			.table("pet")
			.column("id", NUMERIC)
			.column("name", TEXT)
			.column("species", ENUM)
			.column("price", NUMERIC)
			.column("status", ENUM)
			.column("stock", NUMERIC)
			.rowMapper((rs, cols) -> new Pet()
				.setId(rs.getLong("id"))
				.setName(rs.getString("name"))
				.setSpecies(rs.getString("species") == null ? null : Species.valueOf(rs.getString("species")))
				.setPrice(rs.getFloat("price"))
				.setStatus(rs.getString("status") == null ? null : PetStatus.valueOf(rs.getString("status")))
				.setStock(rs.getInt("stock")))
			.connectionSupplier(this::connect)
			.build();
	}

	/** @return A query context over the {@code audit} table, with the same columns as {@code PetStore.AUDIT_QUERY}. */
	public SqlBeanQueryContext<AuditEntry> audit() {
		return SqlBeanQueryContext.create(AuditEntry.class)
			.dialect(PostgresDialect.INSTANCE)
			.table("audit")
			.column("id", NUMERIC)
			.column("at", TIMESTAMP)
			.column("actor", TEXT)
			.column("action", TEXT)
			.column("entity", TEXT)
			.column("entityId", TEXT)
			.column("detail", TEXT)
			.rowMapper((rs, cols) -> new AuditEntry()
				.setId(rs.getLong("id"))
				.setAt(rs.getObject("at", OffsetDateTime.class).toInstant())
				.setActor(rs.getString("actor"))
				.setAction(rs.getString("action"))
				.setEntity(rs.getString("entity"))
				.setEntityId(rs.getString("entityId"))
				.setDetail(rs.getString("detail")))
			.connectionSupplier(this::connect)
			.build();
	}
}
