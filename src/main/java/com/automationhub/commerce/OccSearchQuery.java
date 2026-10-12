package com.automationhub.commerce;

import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Hybris Solr search query: {@code text:sort:facet:value:...}.
 * UAT category PLP sends L1 path plus the selected leaf, e.g.
 * {@code :cagCategory:/electronics:cagCategory:/electronics/audio/audio-earphones}.
 */
public final class OccSearchQuery {

    private OccSearchQuery() {
    }

    public static String normalize(String query) {
        Parsed parsed = parse(query == null ? "" : query);
        List<Term> others = new ArrayList<>();
        Set<String> categories = new LinkedHashSet<>();
        for (Term term : parsed.terms) {
            if (!"cagCategory".equals(term.key)) {
                others.add(term);
                continue;
            }
            if (!StringUtils.hasText(term.value)) {
                continue;
            }
            String path = path(term.value);
            String l1 = l1(path);
            if (StringUtils.hasText(l1)) {
                categories.add(l1);
            }
            categories.add(path);
        }
        List<Term> terms = new ArrayList<>(others);
        for (String category : categories) {
            terms.add(new Term("cagCategory", category));
        }
        return serialize(parsed.text, parsed.sort, terms);
    }

    static Parsed parse(String query) {
        String[] parts = query.split(":", -1);
        Parsed parsed = new Parsed();
        parsed.text = parts.length > 0 ? parts[0] : "";
        parsed.sort = parts.length > 1 ? parts[1] : "";
        parsed.terms = new ArrayList<>();
        for (int i = 2; i + 1 < parts.length; i += 2) {
            if (StringUtils.hasText(parts[i])) {
                parsed.terms.add(new Term(parts[i], parts[i + 1]));
            }
        }
        return parsed;
    }

    static String serialize(String text, String sort, List<Term> terms) {
        StringBuilder builder = new StringBuilder();
        builder.append(text == null ? "" : text).append(':').append(sort == null ? "" : sort);
        for (Term term : terms) {
            builder.append(':').append(term.key).append(':').append(term.value == null ? "" : term.value);
        }
        return builder.toString();
    }

    static String path(String value) {
        String trimmed = value.trim();
        return trimmed.startsWith("/") ? trimmed : "/" + trimmed;
    }

    static String l1(String path) {
        String normalized = path(path);
        String[] segments = normalized.split("/");
        for (String segment : segments) {
            if (StringUtils.hasText(segment)) {
                return "/" + segment;
            }
        }
        return normalized;
    }

    static final class Parsed {
        String text;
        String sort;
        List<Term> terms;
    }

    static final class Term {
        final String key;
        final String value;

        Term(String key, String value) {
            this.key = key;
            this.value = value;
        }
    }
}
