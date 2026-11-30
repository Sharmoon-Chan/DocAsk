package com.kama.jchatmind.integration;

import com.kama.jchatmind.mapper.ChunkBgeM3Mapper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.junit.jupiter.api.*;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Two real isolated-database checks; no production or external provider access. */
@Tag("postgres-it")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RerankMigrationIntegrationTest {
    private static final String DATABASE = "exobrain_rr_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    private static Connection admin;
    private static Connection owner;
    private static String jdbcUrl;
    private static String user;
    private static String password;
    private static String skipReason;

    @BeforeAll
    static void prepareDatabase() throws Exception {
        String adminUrl = System.getenv("EXOBRAIN_IT_JDBC_URL");
        user = System.getenv("EXOBRAIN_IT_USERNAME");
        password = System.getenv("EXOBRAIN_IT_PASSWORD");
        if (adminUrl == null || adminUrl.isBlank()) {
            if (Boolean.parseBoolean(System.getenv("EXOBRAIN_IT_REQUIRE_DATABASE"))) fail("test database is required");
            skipReason = "No test database configured";
            return;
        }
        admin = DriverManager.getConnection(adminUrl, user, password);
        try (var statement = admin.createStatement()) { statement.execute("CREATE DATABASE " + DATABASE); }
        jdbcUrl = adminUrl.replaceFirst("/[^/?]+(\\?|$)", "/" + DATABASE + "$1");
        owner = DriverManager.getConnection(jdbcUrl, user, password);
        executeScript(owner, repoFile("db/jchatmind.sql"));
        for (String name : List.of("20261014-accounts.sql", "20261014-models.sql", "20261016-storage-cleanup.sql",
                "20261017-03-body-index.sql")) executeScript(owner, repoFile("deploy/migrations/" + name));
        assertEquals(DATABASE, scalar(owner, "SELECT current_database()"));
    }

    @BeforeEach
    void requireConfiguredDatabase() { Assumptions.assumeTrue(skipReason == null, skipReason); }

    @AfterAll
    static void dropDatabase() throws Exception {
        if (owner != null) owner.close();
        if (admin != null) {
            try (Connection adminConnection = admin; var statement = adminConnection.createStatement()) {
                statement.execute("DROP DATABASE IF EXISTS " + DATABASE + " WITH (FORCE)");
            }
        }
    }

    @Test
    @Order(1)
    void upgradeDropsOnlyTargetIndexAndIsIdempotent() throws Exception {
        String original = scalar(owner, "SELECT pg_get_indexdef('idx_chunk_bge_m3_embedding'::regclass)");
        assertTrue(original.contains("ivfflat"));
        assertEquals("vector_l2_ops", scalar(owner, "SELECT opc.opcname FROM pg_index i JOIN pg_opclass opc "
                + "ON opc.oid = i.indclass[0] WHERE i.indexrelid = 'idx_chunk_bge_m3_embedding'::regclass"));
        String kb = insertKb();
        String doc = insertDocument(kb);
        insertChunk(kb, doc, null, 0.2, "legacy-marker");
        String beforeRows = scalar(owner, "SELECT json_agg(t ORDER BY id)::text FROM chunk_bge_m3 t");
        Set<String> beforeIndexes = indexes();
        executeScript(owner, repoFile("deploy/migrations/20261129-09-drop-ivfflat.sql"));
        executeScript(owner, repoFile("deploy/migrations/20261129-09-drop-ivfflat.sql"));
        Set<String> expected = new TreeSet<>(beforeIndexes);
        expected.remove("idx_chunk_bge_m3_embedding");
        assertEquals(expected, indexes());
        assertNull(scalar(owner, "SELECT to_regclass('idx_chunk_bge_m3_embedding')"));
        assertEquals(beforeRows, scalar(owner, "SELECT json_agg(t ORDER BY id)::text FROM chunk_bge_m3 t"));
    }

    @Test
    @Order(2)
    void candidateTwentyQueryKeepsKnowledgeBaseAndRevisionScope() throws Exception {
        executeScript(owner, repoFile("deploy/migrations/20261129-09-drop-ivfflat.sql"));
        String kb = insertKb();
        String otherKb = insertKb();
        String doc = insertDocument(kb);
        String otherDoc = insertDocument(otherKb);
        String active = insertRevision(kb, "PUBLISHED");
        String old = insertRevision(kb, "SUPERSEDED");
        String other = insertRevision(otherKb, "PUBLISHED");
        Set<String> expected = new LinkedHashSet<>();
        for (int i = 0; i < 25; i++) {
            String id = insertChunk(kb, doc, active, i + 0.1, "active-" + i);
            if (i < 20) expected.add(id);
        }
        insertChunk(kb, doc, old, 0, "old");
        String legacy = insertChunk(kb, doc, null, 0, "legacy");
        insertChunk(otherKb, otherDoc, other, 0, "other-kb");
        Configuration configuration = new Configuration(new Environment("rerank-it", new SpringManagedTransactionFactory(),
                new DriverManagerDataSource(jdbcUrl, user, password)));
        configuration.getTypeHandlerRegistry().register("com.kama.jchatmind.typehandler");
        try (var stream = Resources.getResourceAsStream("mapper/ChunkBgeM3Mapper.xml")) {
            new XMLMapperBuilder(stream, configuration, "mapper/ChunkBgeM3Mapper.xml", configuration.getSqlFragments()).parse();
        }
        var mapper = new SqlSessionTemplate(new SqlSessionFactoryBuilder().build(configuration)).getMapper(ChunkBgeM3Mapper.class);
        var rows = mapper.searchScoped(kb, active, vector(0), 20);
        assertEquals(20, rows.size());
        assertEquals(new ArrayList<>(expected), rows.stream().map(row -> row.getId()).toList());
        assertTrue(rows.stream().allMatch(row -> kb.equals(row.getKbId()) && active.equals(row.getRevisionId())));
        assertEquals(List.of(legacy), mapper.searchScoped(kb, null, vector(0), 20).stream().map(row -> row.getId()).toList());
    }

    private static Set<String> indexes() throws SQLException {
        Set<String> names = new TreeSet<>();
        try (var statement = owner.createStatement(); var rows = statement.executeQuery("SELECT indexname FROM pg_indexes WHERE schemaname='public'")) {
            while (rows.next()) names.add(rows.getString(1));
        }
        return names;
    }

    private static String insertKb() throws SQLException {
        return scalar(owner, "INSERT INTO knowledge_base(name) VALUES ('rerank-fixture') RETURNING id");
    }

    private static String insertDocument(String kb) throws SQLException {
        return scalar(owner, "INSERT INTO document(kb_id,filename) VALUES ('" + kb + "','fixture.md') RETURNING id");
    }

    private static String insertRevision(String kb, String status) throws SQLException {
        return scalar(owner, "INSERT INTO exobrain_index_revision(kb_id,index_version,status,model_name,dimensions,published_at) VALUES ('"
                + kb + "','body-v1','" + status + "','fixture',1024,NOW()) RETURNING id");
    }

    private static String insertChunk(String kb, String doc, String revision, double seed, String content) throws SQLException {
        return scalar(owner, "INSERT INTO chunk_bge_m3(kb_id,doc_id,content,embedding,revision_id,index_version) VALUES ('" + kb
                + "','" + doc + "','" + content + "','" + vector(seed) + "'::vector," + (revision == null ? "NULL,NULL" : "'" + revision + "','body-v1'") + ") RETURNING id");
    }

    private static String vector(double seed) { return "[" + seed + "," + String.join(",", Collections.nCopies(1023, "0")) + "]"; }

    private static Path repoFile(String relative) {
        Path path = Path.of("..", relative);
        return Files.isRegularFile(path) ? path : Path.of(relative);
    }

    private static void executeScript(Connection connection, Path script) throws Exception {
        for (String sql : PostgresBaselineIntegrationTest.splitStatements(Files.readString(script, StandardCharsets.UTF_8))) {
            try (var statement = connection.createStatement()) { statement.execute(sql); }
        }
    }

    private static String scalar(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement(); var result = statement.executeQuery(sql)) {
            return result.next() ? result.getString(1) : null;
        }
    }
}
