package com.incidenttriage.vector;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Full-text search on {@code vector_store.content_tsv} (see migration V4). */
@Component
public class JdbcKeywordSearch implements KeywordSearch {

    private static final String SQL = """
            SELECT id
            FROM vector_store, to_tsquery('simple', ?) AS q
            WHERE metadata->>'type' = ? AND content_tsv @@ q
            ORDER BY ts_rank_cd(content_tsv, q) DESC, id
            LIMIT ?
            """;

    private final JdbcTemplate jdbc;

    public JdbcKeywordSearch(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<UUID> search(String query, DocType type, int limit) {
        String tsquery = KeywordQuery.from(query);
        if (tsquery.isEmpty()) {
            return List.of();
        }
        return jdbc.query(SQL, (rs, i) -> rs.getObject("id", UUID.class), tsquery, type.name(), limit);
    }
}
