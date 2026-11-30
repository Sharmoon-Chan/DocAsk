package com.kama.jchatmind.integration;

import com.kama.jchatmind.mapper.ChunkBgeM3Mapper;
import com.kama.jchatmind.model.entity.ChunkBgeM3;
import com.kama.jchatmind.retrieval.ScoredChunk;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Real PostgreSQL + pgvector checks in owned throwaway databases; no retrieval or provider calls. */
@Tag("postgres-it")
class KeywordSearchIntegrationTest {
    private static final String SUFFIX = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    private static final String MIGRATION = "20261130-10-keyword-search.sql";
    private static final String SOURCE_HASH = "a".repeat(64);
    private static final String METADATA = "{\"headingPath\":[\"TITLE_ONLY_MARKER\"],\"strategy\":\"body-v1\"}";
    private static final List<String> databases = new ArrayList<>();
    private static final List<String> roles = new ArrayList<>();
    private static Connection admin;
    private static Connection owner;
    private static String adminUrl;
    private static String jdbcUrl;
    private static String user;
    private static String password;
    private static String skipReason;
    private static ChunkBgeM3Mapper mapper;

    @BeforeAll
    static void prepareDatabase() throws Exception {
        adminUrl = setting("exobrain.it.jdbcUrl", "EXOBRAIN_IT_JDBC_URL");
        user = setting("exobrain.it.username", "EXOBRAIN_IT_USERNAME");
        password = setting("exobrain.it.password", "EXOBRAIN_IT_PASSWORD");
        if (adminUrl == null || adminUrl.isBlank()) {
            if (Boolean.parseBoolean(setting("exobrain.it.requireDatabase", "EXOBRAIN_IT_REQUIRE_DATABASE"))) {
                fail("test database is required");
            }
            skipReason = "No test database configured: keyword PostgreSQL checks were NOT executed";
            return;
        }
        admin = DriverManager.getConnection(adminUrl, user, password);
        jdbcUrl = createDatabase("fresh");
        owner = DriverManager.getConnection(jdbcUrl, user, password);
        installBeforeKeyword(owner);
        assertEquals("0", scalar(owner, "SELECT count(*) FROM chunk_bge_m3"));
        executeMigration(owner);
        mapper = mapper(jdbcUrl, user, password);
    }

    @BeforeEach
    void requireConfiguredDatabase() {
        assumeTrue(skipReason == null, skipReason);
    }

    @AfterAll
    static void dropOwnedObjects() throws Exception {
        try {
            if (owner != null) {
                try (Connection connection = owner) {
                    for (String role : roles) {
                        execute(connection, "DROP OWNED BY " + role);
                        execute(connection, "DROP ROLE " + role);
                    }
                }
            }
        } finally {
            if (admin != null) {
                try (Connection connection = admin) {
                    for (String database : databases) {
                        execute(connection, "DROP DATABASE " + database + " WITH (FORCE)");
                    }
                }
            }
        }
    }

    @Test
    void freshMigrationCreatesStoredVectorAndGinAndCanBeRepeated() throws Exception {
        String expression = scalar(owner, "SELECT pg_get_expr(d.adbin,d.adrelid) FROM pg_attribute a "
                + "JOIN pg_attrdef d ON d.adrelid=a.attrelid AND d.adnum=a.attnum "
                + "WHERE a.attrelid='chunk_bge_m3'::regclass AND a.attname='search_tsv' AND a.attgenerated='s'");
        assertEquals("array_to_tsvector(docask_search_terms(content))", expression);
        String index = scalar(owner, "SELECT pg_get_indexdef('idx_chunk_bge_m3_search_tsv'::regclass)");
        assertTrue(index.contains("USING gin (search_tsv)"));
        for (String function : List.of("docask_search_terms(text)", "docask_search_query(text)")) {
            assertEquals("i:s", scalar(owner, "SELECT provolatile::text || ':' || proparallel::text FROM pg_proc WHERE oid=?::regprocedure", function));
        }
        executeMigration(owner);
        executeMigration(owner);
        assertEquals(index, scalar(owner, "SELECT pg_get_indexdef('idx_chunk_bge_m3_search_tsv'::regclass)"));
        assertNull(scalar(owner, "SELECT to_regclass('idx_chunk_bge_m3_embedding')"));
    }

    @Test
    void upgradePopulatesEveryExistingRowAndPreservesOriginalData() throws Exception {
        String upgradeUrl = createDatabase("upgrade");
        try (Connection baseline = DriverManager.getConnection(upgradeUrl, user, password)) {
            installBeforeKeyword(baseline);
            Fixture scope = fixture(baseline);
            insertChunk(baseline, scope, null, UUID.randomUUID().toString(), "legacy 混合检索", 1);
            insertChunk(baseline, scope, scope.revision(), UUID.randomUUID().toString(), "NO_ANSWER_PRODUCED", 2);
            insertChunk(baseline, scope, scope.revision(), UUID.randomUUID().toString(), "", 3);
            insertChunk(baseline, scope, scope.revision(), UUID.randomUUID().toString(), "，。！", 4);
            assertEquals("0", scalar(baseline, "SELECT count(*) FROM information_schema.columns "
                    + "WHERE table_name='chunk_bge_m3' AND column_name='search_tsv'"));
            String before = scalar(baseline, "SELECT jsonb_agg(to_jsonb(c) ORDER BY id)::text FROM chunk_bge_m3 c");
            executeMigration(baseline);
            executeMigration(baseline);
            assertEquals("4", scalar(baseline, "SELECT count(*) FROM chunk_bge_m3 "
                    + "WHERE search_tsv IS NOT NULL AND search_tsv=array_to_tsvector(docask_search_terms(content))"));
            assertEquals(before, scalar(baseline,
                    "SELECT jsonb_agg(to_jsonb(c)-'search_tsv' ORDER BY id)::text FROM chunk_bge_m3 c"));
            assertEquals("2", scalar(baseline, "SELECT count(*) FROM chunk_bge_m3 WHERE search_tsv=''::tsvector"));
        }
    }

    @Test
    void termsUseCOrderingAndHandleMixedSingleEmptyNullAndPunctuation() throws SQLException {
        assertEquals("{answer,no,produced,合检,检索,混合}",
                scalar(owner, "SELECT docask_search_terms(?)::text", "混合检索 NO_ANSWER_PRODUCED"));
        assertEquals("{锁}", scalar(owner, "SELECT docask_search_terms(?)::text", "锁"));
        for (String text : new String[]{"", null, "，。！"}) {
            assertEquals("{}", scalar(owner, "SELECT docask_search_terms(?)::text", text));
        }
        assertEquals("{a12,answer,i,no,produced}",
                scalar(owner, "SELECT docask_search_terms(?)::text", "I i NO_ANSWER_PRODUCED A12 a12"));
        assertEquals("{一鿿}", scalar(owner, "SELECT docask_search_terms(?)::text", "一鿿"));
        assertEquals("{中,文,锁,锁锁}", scalar(owner, "SELECT docask_search_terms(?)::text", "锁 锁锁 中，文"));
    }

    @Test
    void searchQueryUsesOrAndReturnsNullWithoutTerms() throws SQLException {
        assertEquals("'locked' | 'skip' | '什么' | '是什'",
                scalar(owner, "SELECT docask_search_query(?)::text", "SKIP LOCKED 是什么"));
        for (String text : new String[]{"", null, "？？"}) {
            assertNull(scalar(owner, "SELECT docask_search_query(?)::text", text));
        }
        assertEquals("true", scalar(owner, "SELECT ('locked'::tsvector @@ docask_search_query(?))::text", "SKIP LOCKED 是什么"));
    }

    @Test
    void insertedAndUpdatedRowsRegenerateFromContentOnly() throws SQLException {
        Fixture scope = fixture(owner);
        String id = insertChunk(owner, scope, scope.revision(), UUID.randomUUID().toString(), "事务回滚", 1);
        assertEquals("true", scalar(owner, "SELECT (search_tsv=array_to_tsvector(docask_search_terms(content)))::text "
                + "FROM chunk_bge_m3 WHERE id=?::uuid", id));
        assertEquals(List.of(id), ids(search(scope, "事务")));
        assertTrue(search(scope, "TITLE_ONLY_MARKER").isEmpty(), "headingPath must not add search terms");
        execute(owner, "UPDATE chunk_bge_m3 SET content=? WHERE id=?::uuid", "并发队列", id);
        assertTrue(search(scope, "事务").isEmpty());
        assertEquals(List.of(id), ids(search(scope, "并发")));
        String empty = insertChunk(owner, scope, scope.revision(), UUID.randomUUID().toString(), "", 0);
        assertEquals("", scalar(owner, "SELECT search_tsv::text FROM chunk_bge_m3 WHERE id=?::uuid", empty));
    }

    @Test
    void keywordMapperScopesBothKnowledgeBaseAndRevisionBeforeLimit() throws SQLException {
        Fixture first = fixture(owner);
        Fixture second = fixture(owner);
        String active = insertChunk(owner, first, first.revision(), UUID.randomUUID().toString(), "SKIP", 4);
        String other = insertChunk(owner, second, second.revision(), UUID.randomUUID().toString(), "SKIP LOCKED", 0);
        String oldRevision = insertRevision(owner, first.kb(), "SUPERSEDED");
        insertChunk(owner, first, oldRevision, UUID.randomUUID().toString(), "SKIP LOCKED", 0);
        insertChunk(owner, first, null, UUID.randomUUID().toString(), "SKIP LOCKED", 0);
        var rows = mapper.searchKeywordScoped(first.kb(), first.revision(), "SKIP LOCKED", vector(0), 1);
        assertEquals(List.of(active), ids(rows));
        assertEquals(List.of(active), ids(search(first, "SKIP LOCKED")));
        assertEquals(List.of(other), ids(search(second, "SKIP LOCKED")));
        assertTrue(rows.stream().allMatch(row -> first.kb().equals(row.getKbId()) && first.revision().equals(row.getRevisionId())));
        assertTrue(mapper.searchKeywordScoped(first.kb(), second.revision(), "SKIP", vector(0), 20).isEmpty());
        assertTrue(mapper.searchKeywordScoped(first.kb(), null, "SKIP", vector(0), 20).isEmpty(),
                "an accidental null parameter must not select legacy rows");
    }

    @Test
    void chineseBigramsAndEnglishIdentifiersHitAndKeepActualL2AndSourceColumns() throws SQLException {
        Fixture scope = fixture(owner);
        String content = "混合检索 NO_ANSWER_PRODUCED";
        String id = insertChunk(owner, scope, scope.revision(), UUID.randomUUID().toString(), content, 3.5);
        for (String query : List.of("混合", "检索", "NO_ANSWER_PRODUCED", "answer")) {
            var rows = mapper.searchKeywordScoped(scope.kb(), scope.revision(), query, vector(1), 20);
            assertEquals(List.of(id), ids(rows));
            ScoredChunk row = rows.getFirst();
            assertEquals(2.5, row.getDistance(), 1e-9);
            assertTrue(Double.isFinite(row.getKeywordScore()) && row.getKeywordScore() > 0);
            assertEquals(Double.valueOf(scalar(owner,
                    "SELECT ts_rank(search_tsv,docask_search_query(?))::double precision FROM chunk_bge_m3 WHERE id=?::uuid", query, id)),
                    row.getKeywordScore(), "keywordScore must retain PostgreSQL's raw value");
            assertEquals(scope.kb(), row.getKbId());
            assertEquals(scope.doc(), row.getDocId());
            assertEquals(scope.revision(), row.getRevisionId());
            assertEquals("body-v1", row.getIndexVersion());
            assertEquals(content, row.getContent());
            assertEquals(METADATA, row.getMetadata());
            assertEquals(SOURCE_HASH, row.getSourceHash());
            assertEquals(0, row.getChunkOrdinal());
            assertEquals(3, row.getStartLine());
            assertEquals(5, row.getEndLine());
        }
        assertTrue(search(scope, "absentidentifier").isEmpty());
    }

    @Test
    void keywordRankSortsDescendingThenIdAndLimitsWithoutChangingVectorSearch() throws SQLException {
        Fixture scope = fixture(owner);
        String lowId = "00000000-0000-0000-0000-000000000001";
        String highId = "00000000-0000-0000-0000-000000000002";
        insertChunk(owner, scope, scope.revision(), highId, "SKIP LOCKED", 3);
        insertChunk(owner, scope, scope.revision(), lowId, "SKIP LOCKED", 9);
        String partial = insertChunk(owner, scope, scope.revision(), UUID.randomUUID().toString(), "SKIP", 1);
        var rows = search(scope, "SKIP LOCKED");
        assertEquals(List.of(lowId, highId, partial), ids(rows));
        assertEquals(rows.get(0).getKeywordScore(), rows.get(1).getKeywordScore());
        assertTrue(rows.get(1).getKeywordScore() > rows.get(2).getKeywordScore());
        assertEquals(List.of(lowId, highId), ids(mapper.searchKeywordScoped(scope.kb(), scope.revision(), "SKIP LOCKED", vector(0), 2)));
        assertTrue(mapper.searchKeywordScoped(scope.kb(), scope.revision(), "SKIP LOCKED", vector(0), 0).isEmpty());
        var vectorRows = mapper.searchScoped(scope.kb(), scope.revision(), vector(0), 20);
        assertEquals(List.of(partial, highId, lowId), ids(vectorRows));
        assertTrue(vectorRows.stream().allMatch(row -> row.getKeywordScore() == null));
    }

    @Test
    void noTermsMatchNothingAndSqlLookingInputRemainsAParameter() throws SQLException {
        Fixture scope = fixture(owner);
        String id = insertChunk(owner, scope, scope.revision(), UUID.randomUUID().toString(), "SKIP LOCKED", 1);
        for (String query : new String[]{null, "", "？？"}) {
            assertTrue(search(scope, query).isEmpty());
        }
        assertEquals(List.of(id), ids(search(scope, "SKIP'); DROP TABLE chunk_bge_m3; --")));
        assertNotNull(scalar(owner, "SELECT to_regclass('chunk_bge_m3')"));
    }

    @Test
    void restrictedApplicationRoleInsertsGeneratedVectorAndExecutesKeywordMapper() throws Exception {
        Fixture scope = fixture(owner);
        String role = "exobrain_kw_app_" + SUFFIX;
        String rolePassword = UUID.randomUUID().toString();
        execute(owner, "CREATE ROLE " + role + " LOGIN PASSWORD '" + rolePassword + "' NOSUPERUSER NOCREATEDB NOCREATEROLE");
        roles.add(role);
        execute(owner, "GRANT USAGE ON SCHEMA public TO " + role);
        // Same DML grant list as PostgresBaselineIntegrationTest.applicationRoleObeysGrants.
        execute(owner, "GRANT SELECT, INSERT, UPDATE, DELETE ON knowledge_base, document, chunk_bge_m3, "
                + "agent, chat_session, chat_message, exobrain_user, exobrain_login_session, exobrain_resource_acl, "
                + "exobrain_model, exobrain_model_state, exobrain_kb_embedding, exobrain_storage_cleanup TO " + role);
        ChunkBgeM3Mapper applicationMapper = mapper(jdbcUrl, role, rolePassword);
        float[] embedding = new float[1024];
        embedding[0] = 2;
        ChunkBgeM3 chunk = ChunkBgeM3.builder().kbId(scope.kb()).docId(scope.doc())
                .content("混合检索 NO_ANSWER_PRODUCED").metadata(METADATA).embedding(embedding)
                .revisionId(scope.revision()).indexVersion("body-v1").chunkOrdinal(0)
                .sourceHash(SOURCE_HASH).startLine(3).endLine(5)
                .createdAt(LocalDateTime.now()).updatedAt(LocalDateTime.now()).build();
        assertEquals(1, applicationMapper.insertIndexed(chunk));
        assertNotNull(chunk.getId());
        try (Connection application = DriverManager.getConnection(jdbcUrl, role, rolePassword)) {
            assertEquals("false", scalar(application, "SELECT rolsuper::text FROM pg_roles WHERE rolname=current_user"));
            assertEquals("true", scalar(application, "SELECT (search_tsv IS NOT NULL AND "
                    + "search_tsv=array_to_tsvector(docask_search_terms(content)))::text FROM chunk_bge_m3 WHERE id=?::uuid", chunk.getId()));
            assertEquals("42501", assertThrows(SQLException.class,
                    () -> scalar(application, "SELECT count(*) FROM exobrain_index_revision")).getSQLState());
            assertEquals("42501", assertThrows(SQLException.class,
                    () -> execute(application, "CREATE TABLE keyword_forbidden(id int)")).getSQLState());
        }
        var rows = applicationMapper.searchKeywordScoped(scope.kb(), scope.revision(), "混合 NO_ANSWER_PRODUCED", vector(0), 20);
        assertEquals(List.of(chunk.getId()), ids(rows));
        assertEquals(2, rows.getFirst().getDistance(), 1e-9);
        assertNotNull(rows.getFirst().getKeywordScore());
    }

    @Test
    void countSearchTermsUsesDatabaseRulesForMixedEmptyAndNullInputs() {
        assertEquals(6, mapper.countSearchTerms("混合检索 NO_ANSWER_PRODUCED"));
        assertEquals(1, mapper.countSearchTerms("锁"));
        assertEquals(2, mapper.countSearchTerms("SKIP SKIP LOCKED"));
        assertEquals(0, mapper.countSearchTerms(""));
        assertEquals(0, mapper.countSearchTerms("？？"));
        assertEquals(0, mapper.countSearchTerms(null));
    }

    private record Fixture(String kb, String doc, String revision) {}

    private static Fixture fixture(Connection connection) throws SQLException {
        String kb = scalar(connection, "INSERT INTO knowledge_base(name) VALUES ('keyword-fixture') RETURNING id");
        String doc = scalar(connection, "INSERT INTO document(kb_id,filename) VALUES (?::uuid,'fixture.md') RETURNING id", kb);
        String revision = insertRevision(connection, kb, "PUBLISHED");
        execute(connection, "INSERT INTO exobrain_kb_index_state(kb_id,active_revision_id,active_index_version) "
                + "VALUES (?::uuid,?::uuid,'body-v1')", kb, revision);
        return new Fixture(kb, doc, revision);
    }

    private static String insertRevision(Connection connection, String kb, String status) throws SQLException {
        return scalar(connection, "INSERT INTO exobrain_index_revision(kb_id,index_version,status,model_name,dimensions,published_at) "
                + "VALUES (?::uuid,'body-v1',?,'fixture',1024,NOW()) RETURNING id", kb, status);
    }

    private static String insertChunk(Connection connection, Fixture scope, String revision, String id, String content, double seed)
            throws SQLException {
        return scalar(connection, "INSERT INTO chunk_bge_m3(id,kb_id,doc_id,content,metadata,embedding,revision_id,index_version,"
                        + "chunk_ordinal,source_hash,start_line,end_line) VALUES (?::uuid,?::uuid,?::uuid,?,?,?::vector,?::uuid,?,0,?,3,5) RETURNING id",
                id, scope.kb(), scope.doc(), content, METADATA, vector(seed), revision, revision == null ? null : "body-v1", SOURCE_HASH);
    }

    private static List<ScoredChunk> search(Fixture scope, String query) {
        return mapper.searchKeywordScoped(scope.kb(), scope.revision(), query, vector(0), 20);
    }

    private static List<String> ids(List<ScoredChunk> rows) {
        return rows.stream().map(ScoredChunk::getId).toList();
    }

    private static String vector(double seed) {
        return "[" + seed + "," + String.join(",", Collections.nCopies(1023, "0")) + "]";
    }

    private static ChunkBgeM3Mapper mapper(String url, String username, String secret) throws Exception {
        Configuration configuration = new Configuration(new Environment("keyword-it", new SpringManagedTransactionFactory(),
                new DriverManagerDataSource(url, username, secret)));
        configuration.getTypeHandlerRegistry().register("com.kama.jchatmind.typehandler");
        try (var stream = Resources.getResourceAsStream("mapper/ChunkBgeM3Mapper.xml")) {
            new XMLMapperBuilder(stream, configuration, "mapper/ChunkBgeM3Mapper.xml", configuration.getSqlFragments()).parse();
        }
        return new SqlSessionTemplate(new SqlSessionFactoryBuilder().build(configuration)).getMapper(ChunkBgeM3Mapper.class);
    }

    private static String createDatabase(String purpose) throws SQLException {
        String name = "exobrain_kw_" + purpose + "_" + SUFFIX;
        execute(admin, "CREATE DATABASE " + name);
        databases.add(name);
        return adminUrl.replaceFirst("/[^/?]+(\\?|$)", "/" + name + "$1");
    }

    private static void installBeforeKeyword(Connection connection) throws Exception {
        executeScript(connection, repoFile("db/jchatmind.sql"));
        try (var entries = Files.list(repoFile("deploy/migrations/" + MIGRATION).getParent())) {
            for (Path path : entries.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".sql") && !path.getFileName().toString().equals(MIGRATION))
                    .sorted().toList()) {
                executeScript(connection, path);
            }
        }
    }

    private static void executeMigration(Connection connection) throws Exception {
        executeScript(connection, repoFile("deploy/migrations/" + MIGRATION));
    }

    private static void executeScript(Connection connection, Path path) throws Exception {
        for (String sql : PostgresBaselineIntegrationTest.splitStatements(Files.readString(path, StandardCharsets.UTF_8))) {
            execute(connection, sql);
        }
    }

    private static Path repoFile(String relative) {
        Path path = Path.of("..", relative);
        return Files.isRegularFile(path) ? path : Path.of(relative);
    }

    private static String setting(String property, String environment) {
        String value = System.getProperty(property);
        return value == null || value.isBlank() ? System.getenv(environment) : value;
    }

    private static String scalar(Connection connection, String sql, String... parameters) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) statement.setString(i + 1, parameters[i]);
            try (var rows = statement.executeQuery()) {
                return rows.next() ? rows.getString(1) : null;
            }
        }
    }

    private static void execute(Connection connection, String sql, String... parameters) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) statement.setString(i + 1, parameters[i]);
            statement.execute();
        }
    }
}
