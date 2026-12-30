package ru.glitchless.serverlocalization.config;

import net.minecraftforge.common.config.Configuration;
import ru.glitchless.serverlocalization.ServerLocalization;
import java.io.File;

public class ServerLocalizationConfig {
    public static String lang = "zh_CN";
    public static boolean resolveChatTranslations = true;
    public static File configDirectory = new File("config");
    public static File overridesDirectory = new File(configDirectory, "serverlocalization/overrides");

    public static void init(File configFile) {
        configDirectory = configFile.getAbsoluteFile().getParentFile();
        overridesDirectory = new File(configDirectory, "serverlocalization/overrides");
        Configuration config = new Configuration(configFile);
        try {
            config.load();
            lang = config.getString("lang", Configuration.CATEGORY_GENERAL, "zh_CN", "server lang");
            resolveChatTranslations = config.getBoolean("resolveChatTranslations", Configuration.CATEGORY_GENERAL, true,
                "Resolve available translations before sending chat from a dedicated server");
        } catch (Exception e) {
            ServerLocalization.logger.error("Failed to load config", e);
        } finally {
            if (config.hasChanged()) {
                config.save();
            }
        }
    }
}
