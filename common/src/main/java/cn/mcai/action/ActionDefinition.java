package cn.mcai.action;

import com.google.gson.JsonElement;
import com.google.gson.annotations.SerializedName;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A single entry from data/mcai/actions.json. Gson intentionally ignores the
 * weight and cooldownRounds properties because they are not part of selection.
 */
public record ActionDefinition(
        String id,
        String title,
        String description,
        Alignment alignment,
        TargetMode targetMode,
        Executor executor,
        Map<String, JsonElement> parameters,
        boolean enabled
) {
    public ActionDefinition {
        parameters = parameters == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
    }

    public enum Alignment {
        @SerializedName("good")
        GOOD,
        @SerializedName("neutral")
        NEUTRAL,
        @SerializedName("bad")
        BAD
    }

    public enum TargetMode {
        SINGLE,
        ALL,
        SINGLE_OR_ALL
    }

    public enum Executor {
        GIVE,
        EFFECT,
        DROP_EQUIPMENT,
        SCATTER_INVENTORY,
        SHUFFLE_INVENTORY,
        TELEPORT,
        SUMMON,
        XP,
        HEAL,
        FEED,
        REPAIR,
        SOUND,
        ANNOUNCE,
        WEATHER,
        TIME,
        ATTRIBUTE,
        CONTROLS,
        VELOCITY,
        FIREWORK,
        KILL,
        TITLE,
        HURT,
        TELEPORT_RANDOM,
        MOUNT,
        PARTICLE,
        DROP_ITEMS,
        SUMMON_PET,
        TRANSFORM_ITEM,
        BOSSBAR,
        RANDOM_EFFECT
    }
}
