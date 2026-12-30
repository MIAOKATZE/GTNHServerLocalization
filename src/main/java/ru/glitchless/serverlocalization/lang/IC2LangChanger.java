package ru.glitchless.serverlocalization.lang;

import cpw.mods.fml.common.Loader;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

public class IC2LangChanger implements ILangChanger {
    @Override
    public void changeLanguage(Logger logger, String lang) {
        if (!Loader.isModLoaded("IC2")) return;
        try {
            if (!load(IC2LangChanger.class.getClassLoader(), lang, logger)) {
                logger.warn("No IC2 properties for " + lang);
            }
        } catch (IOException e) {
            logger.error("Failed to read IC2 translations for " + lang, e);
        }
    }

    // IC2 Experimental stores its own table outside assets. OtherModChanger
    // handles assets/ic2/lang/*.lang separately, including GregTech additions.
    static boolean load(ClassLoader loader, String lang, Logger logger) throws IOException {
        String canonical = Locale.forLanguageTag(lang.replace('_', '-')).toString();
        String[] variants = { lang, canonical, lang.toLowerCase(Locale.ROOT), lang.toUpperCase(Locale.ROOT) };
        for (String dir : new String[] { "ic2/lang/", "assets/ic2/lang_ic2/", "assets/ic2/lang/" }) {
            for (String locale : variants) {
                String path = dir + locale + ".properties";
                try (InputStream in = loader.getResourceAsStream(path)) {
                    if (in == null) continue;
                    Properties source = new Properties();
                    source.load(new InputStreamReader(in, StandardCharsets.UTF_8));
                    Map<String, String> translations = new HashMap<>();
                    for (String key : source.stringPropertyNames()) {
                        boolean shared = key.startsWith("achievement.") || key.startsWith("itemGroup.")
                                || key.startsWith("death.") || key.startsWith("ic2.");
                        translations.put(shared ? key : "ic2." + key, source.getProperty(key));
                    }
                    StringTranslateHelper.injectTranslations(translations, logger);
                    logger.info("Loaded " + translations.size() + " IC2 translations from " + path);
                    return true;
                }
            }
        }
        return false;
    }
}
