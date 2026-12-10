package com.automationhub.service;

import com.automationhub.dto.HacFilePayload;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class HacFileOutputParser {

    private static final Pattern BEGIN = Pattern.compile("###BEGIN_FILE###\\s+(.+)");
    private static final Pattern ATTR = Pattern.compile("(\\w+)=(\\S+)");
    private static final Pattern LOCATION = Pattern.compile(
            "(?m)^(XML|TXT|REFUND XML|REFUND TXT|SALES CDI|REFUND CDI|SHOP TOGETHER SALES CDI|SHOP TOGETHER REFUND CDI|CUSTOMER CDI|MASTER SALES|MERCHANT SALES|RECEIPT_A|RECEIPT_B|DO_SLIP|ACK_SLIP|DROPSHIP_ACK|AIRWAY_BILL|CANCELLED|PDF):\\s+(\\S+)");
    private static final Pattern S3_LOCATION = Pattern.compile("(?m)^###S3_LOCATION###\\s+(.+)$");

    public List<HacFilePayload> parse(String output) {
        Map<String, HacFilePayload> files = new LinkedHashMap<>();
        if (!StringUtils.hasText(output)) {
            return List.of();
        }
        int cursor = 0;
        while (true) {
            int begin = output.indexOf("###BEGIN_FILE###", cursor);
            if (begin < 0) {
                break;
            }
            int end = output.indexOf("###END_FILE###", begin);
            if (end < 0) {
                break;
            }
            String block = output.substring(begin, end);
            Header header = readHeader(block);
            if (header != null) {
                Map<String, String> attrs = header.attrs;
                String kind = blank(attrs.get("kind"));
                String s3 = blank(attrs.get("s3"));
                String name = sanitizeName(first(attrs.get("file"), attrs.get("name")), s3);
                String content = header.content;
                String key = kind + "|" + s3;
                files.put(key, applyS3(HacFilePayload.builder()
                        .kind(kind)
                        .name(name)
                        .s3(s3)
                        .truncated(Boolean.parseBoolean(attrs.get("truncated")))
                        .existsOnS3(true)
                        .bytes(parseInt(attrs.get("bytes")))
                        .content(content), attrs, s3).build());
            }
            cursor = end + "###END_FILE###".length();
        }
        Matcher locations = LOCATION.matcher(output);
        while (locations.find()) {
            String kind = locations.group(1).trim().replace(' ', '_');
            String s3 = decodeAttr(locations.group(2).trim());
            String key = kind + "|" + s3;
            files.putIfAbsent(key, applyS3(HacFilePayload.builder()
                    .kind(kind)
                    .name(sanitizeName("", s3))
                    .s3(decodeAttr(s3))
                    .existsOnS3(true), Map.of(), s3).build());
        }
        Matcher s3Lines = S3_LOCATION.matcher(output);
        while (s3Lines.find()) {
            Map<String, String> attrs = attrs(s3Lines.group(1));
            String kind = blank(attrs.get("kind")).replace(' ', '_');
            String s3 = blank(attrs.get("s3"));
            if (!StringUtils.hasText(kind) || !StringUtils.hasText(s3)) {
                continue;
            }
            String key = kind + "|" + s3;
            HacFilePayload existing = files.get(key);
            if (existing == null) {
                files.put(key, applyS3(HacFilePayload.builder()
                        .kind(kind)
                        .name(sanitizeName(attrs.get("file"), s3))
                        .s3(s3)
                        .existsOnS3(true), attrs, s3).build());
            } else {
                files.put(key, mergeS3(existing, attrs, s3));
            }
        }
        return new ArrayList<>(files.values());
    }

    private HacFilePayload mergeS3(HacFilePayload file, Map<String, String> attrs, String s3) {
        String mergedName = sanitizeName(first(attrs.get("file"), file.getName()), first(s3, file.getS3()));
        HacFilePayload.HacFilePayloadBuilder builder = HacFilePayload.builder()
                .kind(file.getKind())
                .name(mergedName)
                .s3(StringUtils.hasText(file.getS3()) ? file.getS3() : s3)
                .s3Bucket(file.getS3Bucket())
                .s3Folder(file.getS3Folder())
                .s3Key(file.getS3Key())
                .s3Endpoint(file.getS3Endpoint())
                .truncated(file.isTruncated())
                .existsOnS3(file.isExistsOnS3())
                .content(file.getContent())
                .bytes(file.getBytes());
        HacFilePayload next = applyS3(builder, attrs, s3).build();
        if (!StringUtils.hasText(next.getS3Bucket())) {
            next.setS3Bucket(file.getS3Bucket());
        }
        if (!StringUtils.hasText(next.getS3Folder())) {
            next.setS3Folder(file.getS3Folder());
        }
        if (!StringUtils.hasText(next.getS3Key())) {
            next.setS3Key(file.getS3Key());
        }
        if (!StringUtils.hasText(next.getS3Endpoint())) {
            next.setS3Endpoint(file.getS3Endpoint());
        }
        return next;
    }

    private HacFilePayload.HacFilePayloadBuilder applyS3(
            HacFilePayload.HacFilePayloadBuilder builder,
            Map<String, String> attrs,
            String s3) {
        S3Parts parts = parseS3(s3);
        String bucket = first(attrs.get("bucket"), parts.bucket);
        String key = first(attrs.get("key"), parts.key);
        String folder = first(attrs.get("folder"), folderOf(key));
        String endpoint = first(attrs.get("endpoint"), "");
        if (s3 != null && s3.startsWith("generated://")) {
            return builder;
        }
        return builder
                .s3Bucket(blankToNull(bucket))
                .s3Folder(blankToNull(folder))
                .s3Key(blankToNull(key))
                .s3Endpoint(blankToNull(endpoint));
    }

    private Header readHeader(String block) {
        int start = block.indexOf("###BEGIN_FILE###");
        if (start < 0) {
            return null;
        }
        int bytesAt = block.indexOf("bytes=", start);
        int headerEnd = bytesAt < 0 ? block.indexOf('\n', start) : bytesAt;
        if (headerEnd < 0) {
            headerEnd = block.length();
        }
        if (bytesAt >= 0) {
            headerEnd = bytesAt;
            while (headerEnd < block.length() && !Character.isWhitespace(block.charAt(headerEnd))) {
                headerEnd++;
            }
        }
        String raw = block.substring(start, headerEnd).replace('\n', ' ').replace('\r', ' ');
        Matcher matcher = BEGIN.matcher(raw);
        Map<String, String> values = attrs(matcher.find() ? matcher.group(1) : raw);
        String content = headerEnd < block.length() ? block.substring(headerEnd).replaceFirst("^\\s+", "") : "";
        if (content.endsWith("\n")) {
            content = content.substring(0, content.length() - 1);
        }
        Header header = new Header();
        header.attrs = values;
        header.content = content;
        return header;
    }

    private Map<String, String> attrs(String line) {
        Map<String, String> values = new LinkedHashMap<>();
        if (!StringUtils.hasText(line)) {
            return values;
        }
        Matcher matcher = ATTR.matcher(line.trim());
        while (matcher.find()) {
            values.put(matcher.group(1), decodeAttr(matcher.group(2)));
        }
        return values;
    }

    static String decodeAttr(String value) {
        if (!StringUtils.hasText(value)) {
            return "";
        }
        String text = value.trim().replace("%20", " ").replace("%25", "%");
        return restoreLegacySpaces(text);
    }

    /**
     * Old HAC markers replaced spaces with commas (attrs) or underscores (name=).
     * Restore those only in the file basename so S3 folder commas stay intact.
     */
    static String restoreLegacySpaces(String value) {
        int slash = value.lastIndexOf('/');
        String prefix = slash >= 0 ? value.substring(0, slash + 1) : "";
        String base = slash >= 0 ? value.substring(slash + 1) : value;
        if (base.contains(",") && base.matches(".*[A-Za-z],[A-Za-z0-9].*")) {
            base = base.replace(',', ' ');
        }
        if (base.contains("_") && base.matches("(?i).*_[a-z]+_.*")) {
            base = base.replace("_store_data_", " store data ")
                    .replace("_store_", " store ")
                    .replace("_data_", " data ");
            base = base.replaceAll(" {2,}", " ").trim();
        }
        return prefix + base;
    }

    private S3Parts parseS3(String s3) {
        S3Parts parts = new S3Parts();
        if (!StringUtils.hasText(s3) || !s3.startsWith("s3://")) {
            return parts;
        }
        String path = decodeAttr(s3.substring("s3://".length()));
        int slash = path.indexOf('/');
        if (slash < 0) {
            parts.bucket = path;
            return parts;
        }
        parts.bucket = path.substring(0, slash);
        parts.key = path.substring(slash + 1);
        return parts;
    }

    private String folderOf(String key) {
        if (!StringUtils.hasText(key) || !key.contains("/")) {
            return "";
        }
        return key.substring(0, key.lastIndexOf('/'));
    }

    private String sanitizeName(String name, String s3) {
        String cleaned = decodeAttr(name == null ? "" : name.replaceAll("[\\r\\n]+", "").trim());
        if (cleaned.contains("###") || cleaned.toLowerCase().contains("truncated=")) {
            cleaned = "";
        }
        if (cleaned.length() > 160) {
            cleaned = cleaned.substring(0, 80) + "…" + cleaned.substring(cleaned.length() - 24);
        }
        if (StringUtils.hasText(cleaned) && !"null".equals(cleaned)) {
            return cleaned;
        }
        if (!StringUtils.hasText(s3)) {
            return "";
        }
        int slash = s3.lastIndexOf('/');
        return slash >= 0 ? s3.substring(slash + 1) : s3;
    }

    private static String first(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (StringUtils.hasText(value) && !"null".equalsIgnoreCase(value)) {
                return value.trim();
            }
        }
        return "";
    }

    private static String blank(String value) {
        return value == null ? "" : value.trim();
    }

    private static String blankToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static final class S3Parts {
        private String bucket = "";
        private String key = "";
    }

    private static final class Header {
        private Map<String, String> attrs = Map.of();
        private String content = "";
    }
}
