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

    private static final Pattern HEADER = Pattern.compile(
            "###BEGIN_FILE###\\s+kind=(\\S+)\\s+name=(.*?)\\s+s3=(\\S+)\\s+truncated=(true|false)\\s+bytes=(\\d+)",
            Pattern.DOTALL);
    private static final Pattern LOCATION = Pattern.compile(
            "(?m)^(XML|TXT|REFUND XML|REFUND TXT|SALES CDI|REFUND CDI|SHOP TOGETHER SALES CDI|SHOP TOGETHER REFUND CDI|CUSTOMER CDI|MASTER SALES|MERCHANT SALES|RECEIPT_A|RECEIPT_B|DO_SLIP|ACK_SLIP|DROPSHIP_ACK|AIRWAY_BILL|CANCELLED|PDF):\\s+(\\S+)");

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
            Matcher header = HEADER.matcher(block);
            if (header.find()) {
                String kind = header.group(1).trim();
                String s3 = header.group(3).trim();
                String name = sanitizeName(header.group(2), s3);
                String content = block.substring(header.end()).replaceFirst("^\\s+", "");
                if (content.endsWith("\n")) {
                    content = content.substring(0, content.length() - 1);
                }
                String key = kind + "|" + s3;
                files.put(key, HacFilePayload.builder()
                        .kind(kind)
                        .name(name)
                        .s3(s3)
                        .truncated(Boolean.parseBoolean(header.group(4)))
                        .existsOnS3(true)
                        .bytes(Integer.parseInt(header.group(5)))
                        .content(content)
                        .build());
            }
            cursor = end + "###END_FILE###".length();
        }
        Matcher locations = LOCATION.matcher(output);
        while (locations.find()) {
            String kind = locations.group(1).trim().replace(' ', '_');
            String s3 = locations.group(2).trim();
            String key = kind + "|" + s3;
            files.putIfAbsent(key, HacFilePayload.builder()
                    .kind(kind)
                    .name(sanitizeName("", s3))
                    .s3(s3)
                    .existsOnS3(true)
                    .build());
        }
        return new ArrayList<>(files.values());
    }

    private String sanitizeName(String name, String s3) {
        String cleaned = name == null ? "" : name.replaceAll("[\\r\\n]+", "").trim();
        if (cleaned.contains("###") || cleaned.toLowerCase().contains("truncated=")) {
            cleaned = "";
        }
        if (cleaned.length() > 160) {
            cleaned = cleaned.substring(0, 80) + "…" + cleaned.substring(cleaned.length() - 24);
        }
        if (StringUtils.hasText(cleaned) && !"null".equals(cleaned)) {
            return cleaned;
        }
        int slash = s3.lastIndexOf('/');
        return slash >= 0 ? s3.substring(slash + 1) : s3;
    }
}
