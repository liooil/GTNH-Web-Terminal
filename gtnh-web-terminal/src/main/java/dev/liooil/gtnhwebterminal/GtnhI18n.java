package dev.liooil.gtnhwebterminal;

import java.util.Collections;
import java.util.Locale;
import java.util.Map;

import gregtech.api.enums.Materials;
import gregtech.api.items.MetaGeneratedItemX32;
import gregtech.api.objects.ItemData;
import gregtech.api.util.GTOreDictUnificator;
import net.minecraft.item.ItemStack;

/** Web-only labels. The server's global language tables are never modified. */
public final class GtnhI18n {
    private static final String[] SUPPORTED = { "en_US", "zh_CN" };
    private static volatile Map<String, String> dictionary = Collections.emptyMap();

    private GtnhI18n() {}

    public static String normalizeLocale(String locale) {
        if (locale == null) return "zh_CN";
        String l = locale.trim().toLowerCase(Locale.ROOT).replace('-', '_');
        if (l.startsWith("zh")) return "zh_CN";
        if (l.startsWith("en")) return "en_US";
        return "zh_CN";
    }

    public static String[] supportedLocales() { return SUPPORTED.clone(); }

    static void install(Map<String, String> keys) {
        dictionary = Collections.unmodifiableMap(keys);
    }

    static int size() { return dictionary.size(); }

    /** Inventory translation keys only. Pass through player names and custom container names at the caller. */
    public static String name(String translationKey) {
        if (translationKey == null) return "";
        String label = dictionary.get(translationKey);
        return label == null || label.isEmpty() ? translationKey : label;
    }

    public static String item(ItemStack stack) {
        if (stack == null || stack.getItem() == null) return "";
        if (stack.hasDisplayName() || (stack.hasTagCompound() && stack.getTagCompound().hasKey("title", 8))) {
            return stack.getDisplayName();
        }

        Map<String, String> keys = dictionary;
        if (stack.getItem() instanceof MetaGeneratedItemX32 && Materials.isMaterialItem(stack.getItemDamage())) {
            String generated = materialItem(keys, GTOreDictUnificator.getAssociation(stack));
            if (generated != null) return generated;
        }

        String key = stack.getUnlocalizedName();
        String label = keys.get(key + ".name");
        if (label == null) label = keys.get(key);
        // A template may require stack-specific data, e.g. a player head's owner. Let the item resolve it.
        if (label == null || label.isEmpty() || label.contains("%s") || label.contains("$s")) {
            String display = stack.getDisplayName();
            if (display != null && !display.isEmpty()) return display;
            String registry = net.minecraft.item.Item.itemRegistry.getNameForObject(stack.getItem());
            return registry == null ? key : registry + "@" + stack.getItemDamage();
        }
        return label;
    }

    private static String materialItem(Map<String, String> keys, ItemData data) {
        if (data == null || data.mPrefix == null || data.mMaterial == null || data.mMaterial.mMaterial == null) return null;
        Materials material = data.mMaterial.mMaterial;
        // GT5U selects a material-specific prefix (e.g. dust + Wood uses material_pulp, not material_dust).
        String prefixKey = data.mPrefix.getOreprefixKey(material);
        String special = keys.get(prefixKey + "." + material.getInternalName().toLowerCase(Locale.ROOT));
        if (special != null) return special;

        String format = keys.get(prefixKey);
        if (format == null || format.contains("{")) return null;
        // GT registers Material.* dynamically; the language files use material.* and omit English defaults.
        String key = material.getLocalizedNameKey().toLowerCase(Locale.ROOT);
        String label = keys.getOrDefault(key, material.getDefaultLocalName());
        return format.replace("%s", label);
    }
}
