package io.jenkins.plugins.fleetstages.service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import java.util.ResourceBundle.Control;

/**
 * Loads localized UI strings from {@code io.jenkins.plugins.fleetstages.Messages} (FR-14).
 */
public final class FleetI18nService {

    private static final String BUNDLE_NAME = "io.jenkins.plugins.fleetstages.Messages";
    private static final Control NO_FALLBACK_CONTROL =
            Control.getNoFallbackControl(Control.FORMAT_PROPERTIES);

    private FleetI18nService() {
    }

    /**
     * Returns an unmodifiable key-value dictionary for the given {@link Locale}.
     */
    public static Map<String, String> messagesFor(Locale locale) {
        Locale effective = locale != null ? locale : Locale.ENGLISH;
        try {
            ResourceBundle bundle = ResourceBundle.getBundle(
                    BUNDLE_NAME,
                    effective,
                    FleetI18nService.class.getClassLoader(),
                    NO_FALLBACK_CONTROL);
            Map<String, String> map = new LinkedHashMap<>();
            for (String key : Collections.list(bundle.getKeys())) {
                map.put(key, bundle.getString(key));
            }
            return Collections.unmodifiableMap(map);
        } catch (MissingResourceException ex) {
            return Collections.emptyMap();
        }
    }
}
