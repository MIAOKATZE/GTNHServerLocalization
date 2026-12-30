package ru.glitchless.serverlocalization.lang;

import org.apache.logging.log4j.Logger;
import ru.glitchless.serverlocalization.config.ServerLocalizationConfig;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;

public class TxLoaderChanger implements ILangChanger {
    @Override
    public void changeLanguage(Logger logger, String lang) throws LangNotFoundException {
        load(logger, lang, ServerLocalizationConfig.configDirectory);
    }

    void load(Logger logger, String lang, File configDir) {
        logger.info("TxLoaderChanger: Starting to load language " + lang + " from txloader directories...");

        // Load from both directories
        loadFromDirectory(configDir, "txloader/load", lang, logger);
        loadFromDirectory(configDir, "txloader/forceload", lang, logger);
    }

    private void loadFromDirectory(File baseDir, String path, String lang, Logger logger) {
        File txLoaderDir = new File(baseDir, path);
        if (!txLoaderDir.exists()) {
            logger.info("TxLoaderChanger: " + path + " directory not found, skipping.");
            return;
        }

        // Recursively find all .lang files
        findAndLoadLangFiles(txLoaderDir, lang, logger);
    }

    private void findAndLoadLangFiles(File dir, String lang, Logger logger) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        Arrays.sort(files, Comparator.comparing(File::getName));

        for (File file : files) {
            if (file.isDirectory()) {
                findAndLoadLangFiles(file, lang, logger);
            } else if (file.getName().equalsIgnoreCase(lang + ".lang")) {
                try {
                    loadLanguageFile(file, logger);
                } catch (Exception e) {
                    logger.error("Failed to load language file: " + file.getAbsolutePath(), e);
                }
            }
        }
    }

    private void loadLanguageFile(File langFile, Logger logger) throws Exception {
        try (FileInputStream fis = new FileInputStream(langFile);
             InputStreamReader reader = new InputStreamReader(fis, "UTF-8")) {

            Map<String, String> translations = LanguageFileReader.read(reader);

            // Inject all translations through the shared helper
            StringTranslateHelper.injectTranslations(translations, logger);

            logger.info("TxLoaderChanger: Loaded " + translations.size() + " translations from " + langFile.getAbsolutePath());
        }
    }
}
