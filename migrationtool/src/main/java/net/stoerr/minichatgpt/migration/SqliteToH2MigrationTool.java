package net.stoerr.minichatgpt.migration;

import com.fasterxml.jackson.core.type.TypeReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.stoerr.minichatgpt.service.DatabaseInitializationService;
import net.stoerr.minichatgpt.service.JsonSupport;
import org.sqlite.SQLiteConfig;

public class SqliteToH2MigrationTool {

    private static final List<String> TABLES_IN_IMPORT_ORDER = List.of(
            "projects",
            "conversations",
            "messages",
            "kb_files",
            "documents",
            "document_chunks"
    );

    private static final List<String> TABLES_IN_DELETE_ORDER = List.of(
            "document_chunks",
            "documents",
            "kb_files",
            "messages",
            "conversations",
            "projects"
    );

    public static void main(String[] args) throws Exception {
        CliOptions options = CliOptions.parse(args);
        SqliteToH2MigrationTool tool = new SqliteToH2MigrationTool();
        MigrationReport report = tool.run(options);
        String reportText = JsonSupport.write(report);
        System.out.println(reportText);
        if (options.reportPath() != null) {
            Path absoluteReportPath = options.reportPath().toAbsolutePath();
            Path parent = absoluteReportPath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(absoluteReportPath, reportText);
        }
    }

    MigrationReport run(CliOptions options) throws Exception {
        try (Connection sqlite = openSqliteReadOnly(options.sqlitePath());
             Connection h2 = DriverManager.getConnection(h2JdbcUrl(options.h2Path()), "sa", "")) {
            h2.setAutoCommit(false);
            try {
                verifySource(sqlite);
                verifyTargetSchema(h2);
                verifyTargetReadiness(h2, options.truncateTarget());
                if (options.truncateTarget()) {
                    clearTarget(h2);
                } else {
                    clearSeededEmptyTarget(h2);
                }
                Map<String, Integer> migratedCounts = migrate(sqlite, h2);
                Map<String, Integer> skippedCounts = skippedCounts(sqlite);
                long nextMessageId = resetMessageIdentity(h2);
                validateMigration(sqlite, h2, migratedCounts, skippedCounts);
                h2.commit();
                return new MigrationReport(
                        options.sqlitePath().toAbsolutePath().toString(),
                        options.h2Path().toAbsolutePath().toString(),
                        migratedCounts,
                        skippedCounts,
                        nextMessageId,
                        "ok"
                );
            } catch (Exception exception) {
                h2.rollback();
                throw exception;
            }
        }
    }

    private void verifySource(Connection sqlite) throws SQLException {
        for (String table : TABLES_IN_IMPORT_ORDER) {
            requireTable(sqlite, table);
        }
    }

    private void verifyTargetSchema(Connection h2) throws SQLException {
        for (String table : TABLES_IN_IMPORT_ORDER) {
            requireTable(h2, table);
        }
        requireColumn(h2, "MESSAGES", "TOOL_CALLS");
        requireColumn(h2, "MESSAGES", "TOOL_NAME");
        requireColumn(h2, "CONVERSATIONS", "ROOT_MESSAGE_ID");
    }

    private void verifyTargetReadiness(Connection h2, boolean truncateTarget) throws SQLException {
        Map<String, Integer> counts = currentCounts(h2);
        if (truncateTarget) {
            return;
        }
        boolean hasOnlySeedDefaultProject = counts.get("projects") == 1 && hasOnlyDefaultProject(h2);
        boolean emptyBusinessTables = counts.get("conversations") == 0
                && counts.get("messages") == 0
                && counts.get("kb_files") == 0
                && counts.get("documents") == 0
                && counts.get("document_chunks") == 0;
        if (!(emptyBusinessTables && (counts.get("projects") == 0 || hasOnlySeedDefaultProject))) {
            throw new IllegalStateException(
                    "Target H2 database is not empty enough. Use --truncate-target or provide a fresh app-created database."
            );
        }
    }

    private void clearSeededEmptyTarget(Connection h2) throws SQLException {
        try (Statement statement = h2.createStatement()) {
            statement.executeUpdate("delete from projects");
        }
    }

    private void clearTarget(Connection h2) throws SQLException {
        try (Statement statement = h2.createStatement()) {
            for (String table : TABLES_IN_DELETE_ORDER) {
                statement.executeUpdate("delete from " + table);
            }
        }
    }

    private Map<String, Integer> migrate(Connection sqlite, Connection h2) throws SQLException {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("projects", migrateProjects(sqlite, h2));
        counts.put("conversations", migrateConversations(sqlite, h2));
        counts.put("messages", migrateMessages(sqlite, h2));
        counts.put("kb_files", migrateKbFiles(sqlite, h2));
        counts.put("documents", migrateDocuments(sqlite, h2));
        counts.put("document_chunks", migrateDocumentChunks(sqlite, h2));
        return counts;
    }

    private int migrateProjects(Connection sqlite, Connection h2) throws SQLException {
        String select = "select id, name, description, notes, system_prompt, created_at, updated_at from projects order by id";
        String insert = "insert into projects (id, name, description, notes, system_prompt, created_at, updated_at) values (?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement source = sqlite.prepareStatement(select);
             ResultSet rows = source.executeQuery();
             PreparedStatement target = h2.prepareStatement(insert)) {
            int count = 0;
            while (rows.next()) {
                target.setString(1, rows.getString("id"));
                target.setString(2, rows.getString("name"));
                target.setString(3, rows.getString("description"));
                target.setString(4, rows.getString("notes"));
                target.setString(5, rows.getString("system_prompt"));
                target.setObject(6, rows.getObject("created_at"));
                target.setObject(7, rows.getObject("updated_at"));
                target.executeUpdate();
                count++;
            }
            return count;
        }
    }

    private int migrateConversations(Connection sqlite, Connection h2) throws SQLException {
        Set<String> columns = tableColumns(sqlite, "conversations");
        String select = """
                select id,
                       title,
                       %s as project_id,
                       %s as search_agent_enabled,
                       %s as canvas_markdown,
                       %s as canvas_updated_at,
                       %s as canvas_updated_by,
                       %s as root_message_id,
                       created_at,
                       updated_at
                from conversations
                order by created_at, id
                """.formatted(
                sourceColumn(columns, "project_id", quoteSql(DatabaseInitializationService.DEFAULT_PROJECT_ID)),
                sourceColumn(columns, "search_agent_enabled", "0"),
                sourceColumn(columns, "canvas_markdown", "''"),
                sourceColumn(columns, "canvas_updated_at"),
                sourceColumn(columns, "canvas_updated_by"),
                sourceColumn(columns, "root_message_id")
        );
        String insert = """
                insert into conversations
                (id, title, project_id, search_agent_enabled, canvas_markdown, canvas_updated_at, canvas_updated_by,
                 root_message_id, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement source = sqlite.prepareStatement(select);
             ResultSet rows = source.executeQuery();
             PreparedStatement target = h2.prepareStatement(insert)) {
            int count = 0;
            while (rows.next()) {
                String projectId = rows.getString("project_id");
                target.setString(1, rows.getString("id"));
                target.setString(2, rows.getString("title"));
                target.setString(3, projectId == null || projectId.isBlank()
                        ? DatabaseInitializationService.DEFAULT_PROJECT_ID
                        : projectId);
                target.setBoolean(4, rows.getInt("search_agent_enabled") != 0);
                target.setString(5, rows.getString("canvas_markdown"));
                target.setObject(6, rows.getObject("canvas_updated_at"));
                target.setString(7, rows.getString("canvas_updated_by"));
                setNullableLong(target, 8, rows.getObject("root_message_id"));
                target.setObject(9, rows.getObject("created_at"));
                target.setObject(10, rows.getObject("updated_at"));
                target.executeUpdate();
                count++;
            }
            return count;
        }
    }

    private int migrateMessages(Connection sqlite, Connection h2) throws SQLException {
        Set<String> columns = tableColumns(sqlite, "messages");
        String select = """
                select m.id,
                       m.conversation_id,
                       %s as parent_id,
                       %s as active_child_id,
                       m.role,
                       m.content,
                       %s as metadata,
                       %s as tool_calls,
                       %s as tool_call_id,
                       %s as name,
                       m.created_at
                from messages m
                join conversations c on c.id = m.conversation_id
                order by m.id
                """.formatted(
                sourceQualifiedColumn(columns, "m", "parent_id"),
                sourceQualifiedColumn(columns, "m", "active_child_id"),
                sourceQualifiedColumn(columns, "m", "metadata", "'{}'"),
                sourceQualifiedColumn(columns, "m", "tool_calls"),
                sourceQualifiedColumn(columns, "m", "tool_call_id"),
                sourceQualifiedColumn(columns, "m", "name")
        );
        String insert = """
                insert into messages
                (id, conversation_id, parent_id, active_child_id, role, content, metadata, tool_calls, tool_call_id, tool_name, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement source = sqlite.prepareStatement(select);
             ResultSet rows = source.executeQuery();
             PreparedStatement target = h2.prepareStatement(insert)) {
            int count = 0;
            while (rows.next()) {
                MessagePayload payload = normalizeMessagePayload(
                        rows.getString("metadata"),
                        rows.getString("tool_calls"),
                        rows.getString("tool_call_id"),
                        rows.getString("name")
                );
                target.setLong(1, rows.getLong("id"));
                target.setString(2, rows.getString("conversation_id"));
                setNullableLong(target, 3, rows.getObject("parent_id"));
                setNullableLong(target, 4, rows.getObject("active_child_id"));
                target.setString(5, rows.getString("role"));
                target.setString(6, rows.getString("content"));
                target.setString(7, payload.metadataJson());
                target.setString(8, payload.toolCallsJson());
                target.setString(9, payload.toolCallId());
                target.setString(10, payload.toolName());
                target.setObject(11, rows.getObject("created_at"));
                target.executeUpdate();
                count++;
            }
            return count;
        }
    }

    private int migrateKbFiles(Connection sqlite, Connection h2) throws SQLException {
        String select = "select id, project_id, path, md5, size, content, created_at, updated_at from kb_files order by project_id, path";
        String insert = """
                insert into kb_files (id, project_id, path, md5, size, content, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement source = sqlite.prepareStatement(select);
             ResultSet rows = source.executeQuery();
             PreparedStatement target = h2.prepareStatement(insert)) {
            int count = 0;
            while (rows.next()) {
                target.setString(1, rows.getString("id"));
                target.setString(2, rows.getString("project_id"));
                target.setString(3, rows.getString("path"));
                target.setString(4, rows.getString("md5"));
                target.setLong(5, rows.getLong("size"));
                target.setBytes(6, rows.getBytes("content"));
                target.setObject(7, rows.getObject("created_at"));
                target.setObject(8, rows.getObject("updated_at"));
                target.executeUpdate();
                count++;
            }
            return count;
        }
    }

    private int migrateDocuments(Connection sqlite, Connection h2) throws SQLException {
        String select = """
                select id, project_id, kb_file_id, name, original_filename, mime_type, size, content,
                       summary, embedding, embedding_norm, created_at, updated_at
                from documents
                order by project_id, id
                """;
        String insert = """
                insert into documents
                (id, project_id, kb_file_id, name, original_filename, mime_type, size, content,
                 summary, embedding, embedding_norm, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement source = sqlite.prepareStatement(select);
             ResultSet rows = source.executeQuery();
             PreparedStatement target = h2.prepareStatement(insert)) {
            int count = 0;
            while (rows.next()) {
                target.setString(1, rows.getString("id"));
                target.setString(2, rows.getString("project_id"));
                target.setString(3, rows.getString("kb_file_id"));
                target.setString(4, rows.getString("name"));
                target.setString(5, rows.getString("original_filename"));
                target.setString(6, rows.getString("mime_type"));
                target.setLong(7, rows.getLong("size"));
                target.setString(8, rows.getString("content"));
                target.setString(9, rows.getString("summary"));
                target.setString(10, rows.getString("embedding"));
                target.setDouble(11, rows.getDouble("embedding_norm"));
                target.setObject(12, rows.getObject("created_at"));
                target.setObject(13, rows.getObject("updated_at"));
                target.executeUpdate();
                count++;
            }
            return count;
        }
    }

    private int migrateDocumentChunks(Connection sqlite, Connection h2) throws SQLException {
        String select = """
                select id, document_id, project_id, chunk_index, heading, content, summary, embedding,
                       embedding_norm, created_at, updated_at
                from document_chunks
                order by project_id, document_id, chunk_index
                """;
        String insert = """
                insert into document_chunks
                (id, document_id, project_id, chunk_index, heading, content, summary, embedding,
                 embedding_norm, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (PreparedStatement source = sqlite.prepareStatement(select);
             ResultSet rows = source.executeQuery();
             PreparedStatement target = h2.prepareStatement(insert)) {
            int count = 0;
            while (rows.next()) {
                target.setString(1, rows.getString("id"));
                target.setString(2, rows.getString("document_id"));
                target.setString(3, rows.getString("project_id"));
                target.setInt(4, rows.getInt("chunk_index"));
                target.setString(5, rows.getString("heading"));
                target.setString(6, rows.getString("content"));
                target.setString(7, rows.getString("summary"));
                target.setString(8, rows.getString("embedding"));
                target.setDouble(9, rows.getDouble("embedding_norm"));
                target.setObject(10, rows.getObject("created_at"));
                target.setObject(11, rows.getObject("updated_at"));
                target.executeUpdate();
                count++;
            }
            return count;
        }
    }

    private long resetMessageIdentity(Connection h2) throws SQLException {
        long nextId;
        try (Statement statement = h2.createStatement();
             ResultSet resultSet = statement.executeQuery("select coalesce(max(id), 0) + 1 as next_id from messages")) {
            resultSet.next();
            nextId = resultSet.getLong("next_id");
        }
        try (Statement statement = h2.createStatement()) {
            statement.execute("alter table messages alter column id restart with " + nextId);
        }
        return nextId;
    }

    private void validateMigration(
            Connection sqlite,
            Connection h2,
            Map<String, Integer> migratedCounts,
            Map<String, Integer> skippedCounts
    ) throws SQLException {
        Map<String, Integer> sourceCounts = expectedSourceCounts(sqlite);
        Map<String, Integer> targetCounts = currentCounts(h2);
        for (String table : TABLES_IN_IMPORT_ORDER) {
            if (!sourceCounts.get(table).equals(targetCounts.get(table))) {
                throw new IllegalStateException("Row count mismatch for " + table + ": source=" + sourceCounts.get(table)
                        + ", target=" + targetCounts.get(table));
            }
            if (!sourceCounts.get(table).equals(migratedCounts.get(table))) {
                throw new IllegalStateException("Inserted count mismatch for " + table + ": migrated=" + migratedCounts.get(table)
                        + ", source=" + sourceCounts.get(table));
            }
        }
        validateExists(h2, "select count(*) from conversations c where c.root_message_id is not null and not exists (select 1 from messages m where m.id = c.root_message_id)", "Missing conversation root_message_id target");
        validateExists(h2, "select count(*) from messages m where m.parent_id is not null and not exists (select 1 from messages p where p.id = m.parent_id)", "Missing message parent_id target");
        validateExists(h2, "select count(*) from messages m where m.active_child_id is not null and not exists (select 1 from messages c where c.id = m.active_child_id)", "Missing message active_child_id target");
        validateExists(h2, "select count(*) from documents d where d.kb_file_id is not null and not exists (select 1 from kb_files f where f.id = d.kb_file_id)", "Missing documents.kb_file_id target");
        validateExists(h2, "select count(*) from document_chunks c where not exists (select 1 from documents d where d.id = c.document_id)", "Missing chunk document target");
        validateExists(h2, "select count(*) from document_chunks c where not exists (select 1 from projects p where p.id = c.project_id)", "Missing chunk project target");
        if (skippedCounts.getOrDefault("messages", 0) != 0) {
            validateSkippedMessages(sqlite, skippedCounts.get("messages"));
        }
    }

    private Map<String, Integer> currentCounts(Connection connection) throws SQLException {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String table : TABLES_IN_IMPORT_ORDER) {
            try (Statement statement = connection.createStatement();
                 ResultSet rows = statement.executeQuery("select count(*) as c from " + table)) {
                rows.next();
                counts.put(table, rows.getInt("c"));
            }
        }
        return counts;
    }

    private Map<String, Integer> expectedSourceCounts(Connection sqlite) throws SQLException {
        Map<String, Integer> counts = currentCounts(sqlite);
        counts.put("messages", count(sqlite, """
                select count(*)
                from messages m
                join conversations c on c.id = m.conversation_id
                """));
        return counts;
    }

    private Map<String, Integer> skippedCounts(Connection sqlite) throws SQLException {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("messages", count(sqlite, """
                select count(*)
                from messages m
                left join conversations c on c.id = m.conversation_id
                where c.id is null
                """));
        return counts;
    }

    private void validateExists(Connection connection, String sql, String message) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            rows.next();
            if (rows.getInt(1) != 0) {
                throw new IllegalStateException(message);
            }
        }
    }

    private void validateSkippedMessages(Connection sqlite, int expectedSkippedCount) throws SQLException {
        int actualSkippedCount = count(sqlite, """
                select count(*)
                from messages m
                left join conversations c on c.id = m.conversation_id
                where c.id is null
                """);
        if (actualSkippedCount != expectedSkippedCount) {
            throw new IllegalStateException(
                    "Skipped orphan message count changed during migration: expected=" + expectedSkippedCount
                            + ", actual=" + actualSkippedCount
            );
        }
    }

    private int count(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery(sql)) {
            rows.next();
            return rows.getInt(1);
        }
    }

    private boolean hasOnlyDefaultProject(Connection h2) throws SQLException {
        try (PreparedStatement statement = h2.prepareStatement("select id from projects");
             ResultSet rows = statement.executeQuery()) {
            if (!rows.next()) {
                return false;
            }
            String firstId = rows.getString("id");
            return DatabaseInitializationService.DEFAULT_PROJECT_ID.equals(firstId) && !rows.next();
        }
    }

    private Set<String> tableColumns(Connection connection, String table) throws SQLException {
        Set<String> columns = new LinkedHashSet<>();
        try (ResultSet resultSet = connection.getMetaData().getColumns(null, null, table.toUpperCase(), null)) {
            while (resultSet.next()) {
                columns.add(resultSet.getString("COLUMN_NAME").toLowerCase());
            }
        }
        if (!columns.isEmpty()) {
            return columns;
        }
        try (ResultSet resultSet = connection.getMetaData().getColumns(null, null, table, null)) {
            while (resultSet.next()) {
                columns.add(resultSet.getString("COLUMN_NAME").toLowerCase());
            }
        }
        return columns;
    }

    private void requireTable(Connection connection, String table) throws SQLException {
        try (ResultSet tables = connection.getMetaData().getTables(null, null, table.toUpperCase(), null)) {
            if (!tables.next()) {
                try (ResultSet lower = connection.getMetaData().getTables(null, null, table, null)) {
                    if (!lower.next()) {
                        throw new IllegalStateException("Required table missing: " + table);
                    }
                }
            }
        }
    }

    private void requireColumn(Connection connection, String table, String column) throws SQLException {
        try (ResultSet columns = connection.getMetaData().getColumns(null, null, table, column)) {
            if (!columns.next()) {
                throw new IllegalStateException("Required column missing: " + table + "." + column);
            }
        }
    }

    private String sourceColumn(Set<String> columns, String column) {
        return sourceColumn(columns, column, "null");
    }

    private String sourceColumn(Set<String> columns, String column, String fallbackExpression) {
        return columns.contains(column) ? column : fallbackExpression;
    }

    private String sourceQualifiedColumn(Set<String> columns, String qualifier, String column) {
        return sourceQualifiedColumn(columns, qualifier, column, "null");
    }

    private String sourceQualifiedColumn(Set<String> columns, String qualifier, String column, String fallbackExpression) {
        return columns.contains(column) ? qualifier + "." + column : fallbackExpression;
    }

    private String quoteSql(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    private void setNullableLong(PreparedStatement statement, int index, Object value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.BIGINT);
            return;
        }
        statement.setLong(index, ((Number) value).longValue());
    }

    private String defaultJson(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value;
    }

    private String nullableText(String value) {
        return (value == null || value.isBlank()) ? null : value;
    }

    private String sqliteJdbcUrl(Path sqlitePath) {
        return "jdbc:sqlite:" + sqlitePath.toAbsolutePath();
    }

    private String h2JdbcUrl(Path h2Path) {
        return "jdbc:h2:file:" + h2Path.toAbsolutePath();
    }

    private Connection openSqliteReadOnly(Path sqlitePath) throws SQLException {
        SQLiteConfig config = new SQLiteConfig();
        config.setReadOnly(true);
        return config.createConnection(sqliteJdbcUrl(sqlitePath));
    }

    private MessagePayload normalizeMessagePayload(
            String metadataJson,
            String toolCallsJson,
            String toolCallId,
            String toolName
    ) {
        String normalizedMetadataJson = defaultJson(metadataJson, "{}");
        String normalizedToolCallsJson = nullableText(toolCallsJson);
        String normalizedToolCallId = nullableText(toolCallId);
        String normalizedToolName = nullableText(toolName);
        if (normalizedToolCallsJson != null || normalizedToolCallId != null || normalizedToolName != null) {
            return new MessagePayload(normalizedMetadataJson, normalizedToolCallsJson, normalizedToolCallId, normalizedToolName);
        }
        try {
            Map<String, Object> metadata = JsonSupport.convert(
                    new com.fasterxml.jackson.databind.ObjectMapper().readValue(
                            normalizedMetadataJson,
                            new TypeReference<Map<String, Object>>() { }
                    ),
                    new TypeReference<Map<String, Object>>() { }
            );
            if (metadata.isEmpty()) {
                return new MessagePayload(normalizedMetadataJson, null, null, null);
            }
            Object extractedToolCalls = metadata.remove("tool_calls");
            Object extractedToolCallId = metadata.remove("tool_call_id");
            Object extractedToolName = metadata.remove("name");
            return new MessagePayload(
                    JsonSupport.write(metadata),
                    extractedToolCalls == null ? null : JsonSupport.write(extractedToolCalls),
                    extractedToolCallId == null ? null : String.valueOf(extractedToolCallId),
                    extractedToolName == null ? null : String.valueOf(extractedToolName)
            );
        } catch (Exception ignored) {
            return new MessagePayload(normalizedMetadataJson, null, null, null);
        }
    }

    record CliOptions(Path sqlitePath, Path h2Path, boolean truncateTarget, Path reportPath) {
        static CliOptions parse(String[] args) {
            Path sqlite = null;
            Path h2 = null;
            boolean truncate = false;
            Path report = null;
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                switch (arg) {
                    case "--sqlite" -> sqlite = Path.of(requireValue(args, ++i, "--sqlite"));
                    case "--h2" -> h2 = Path.of(requireValue(args, ++i, "--h2"));
                    case "--truncate-target" -> truncate = true;
                    case "--report" -> report = Path.of(requireValue(args, ++i, "--report"));
                    default -> throw new IllegalArgumentException("Unknown argument: " + arg);
                }
            }
            if (sqlite == null || h2 == null) {
                throw new IllegalArgumentException("Usage: --sqlite <path> --h2 <path> [--truncate-target] [--report <path>]");
            }
            return new CliOptions(sqlite, h2, truncate, report);
        }

        private static String requireValue(String[] args, int index, String option) {
            if (index >= args.length) {
                throw new IllegalArgumentException("Missing value for " + option);
            }
            return args[index];
        }
    }

    record MigrationReport(
            String sqlitePath,
            String h2Path,
            Map<String, Integer> migratedCounts,
            Map<String, Integer> skippedCounts,
            long nextMessageId,
            String status
    ) { }

    record MessagePayload(String metadataJson, String toolCallsJson, String toolCallId, String toolName) { }
}
