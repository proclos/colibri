package com.proclos.colibriweb.system;

import jakarta.faces.component.UIComponent;
import jakarta.faces.context.FacesContext;
import jakarta.faces.convert.Converter;
import jakarta.faces.convert.FacesConverter;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

@FacesConverter("instantConverter")
public class DynamicInstantConverter implements Converter<Instant> {

    private static final String DEFAULT_PATTERN = "dd.MM.yyyy HH:mm";
    private static final ZoneId APP_ZONE = ZoneId.systemDefault(); // Or use a fixed one like ZoneId.of("UTC")

    private DateTimeFormatter getFormatter(UIComponent component) {
        // Look for a "pattern" attribute passed from the JSF page
        String pattern = (String) component.getAttributes().get("pattern");
        if (pattern == null || pattern.trim().isEmpty()) {
            pattern = DEFAULT_PATTERN;
        }
        return DateTimeFormatter.ofPattern(pattern).withZone(APP_ZONE);
    }

    @Override
    public Instant getAsObject(FacesContext context, UIComponent component, String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return Instant.from(getFormatter(component).parse(value));
    }

    @Override
    public String getAsString(FacesContext context, UIComponent component, Instant value) {
        if (value == null) {
            return "";
        }
        return getFormatter(component).format(value);
    }
}