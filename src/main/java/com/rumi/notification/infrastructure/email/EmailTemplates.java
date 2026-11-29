package com.rumi.notification.infrastructure.email;

import org.springframework.core.io.ClassPathResource;
import org.springframework.web.util.HtmlUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renders the templates in classpath:email/ ({@code <name>.html} and {@code <name>.txt}) by replacing
 * {@code {{variable}}}. Values are HTML-escaped in the HTML version. A variable without a value fails, so a
 * template never goes out with a placeholder in it.
 */
public class EmailTemplates {

    private static final Pattern VARIABLE = Pattern.compile("\\{\\{([a-zA-Z]+)}}");

    public record Rendered(String html, String text) {
    }

    public Rendered render(String name, Map<String, String> values) {
        return new Rendered(
                replace(read("email/" + name + ".html"), values, true),
                replace(read("email/" + name + ".txt"), values, false));
    }

    private static String replace(String template, Map<String, String> values, boolean html) {
        Matcher matcher = VARIABLE.matcher(template);
        StringBuilder rendered = new StringBuilder();
        while (matcher.find()) {
            String value = values.get(matcher.group(1));
            if (value == null) {
                throw new IllegalStateException("No value for {{" + matcher.group(1) + "}}");
            }
            matcher.appendReplacement(rendered,
                    Matcher.quoteReplacement(html ? HtmlUtils.htmlEscape(value, "UTF-8") : value));
        }
        matcher.appendTail(rendered);
        return rendered.toString();
    }

    private static String read(String path) {
        try (InputStream content = new ClassPathResource(path).getInputStream()) {
            return new String(content.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException missing) {
            throw new UncheckedIOException("Email template not found: " + path, missing);
        }
    }
}
