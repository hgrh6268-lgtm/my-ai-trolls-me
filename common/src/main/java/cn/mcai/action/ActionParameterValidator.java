package cn.mcai.action;

import com.google.gson.JsonElement;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Pure Gson/Java validation; calling this class does not bootstrap Minecraft. */
public final class ActionParameterValidator {
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private static final Set<String> SUMMONABLE_ENTITIES = Set.of(
            "minecraft:cow", "minecraft:sheep", "minecraft:chicken", "minecraft:pig",
            "minecraft:rabbit", "minecraft:cat", "minecraft:wolf", "minecraft:fox",
            "minecraft:frog", "minecraft:llama", "minecraft:villager", "minecraft:zombie",
            "minecraft:bee", "minecraft:parrot", "minecraft:bat", "minecraft:squid",
            "minecraft:glow_squid", "minecraft:axolotl", "minecraft:turtle",
            "minecraft:panda", "minecraft:ocelot", "minecraft:horse", "minecraft:donkey",
            "minecraft:camel"
    );
    private static final Set<String> EFFECTS = Set.of(
            "minecraft:speed", "minecraft:haste", "minecraft:regeneration", "minecraft:resistance",
            "minecraft:fire_resistance", "minecraft:water_breathing", "minecraft:night_vision",
            "minecraft:slow_falling", "minecraft:absorption", "minecraft:glowing",
            "minecraft:slowness", "minecraft:mining_fatigue", "minecraft:jump_boost",
            "minecraft:blindness", "minecraft:darkness", "minecraft:nausea",
            "minecraft:hunger", "minecraft:weakness", "minecraft:unluck",
            "minecraft:levitation", "minecraft:poison", "minecraft:dolphins_grace",
            "minecraft:luck"
    );
    private static final Set<String> SOUNDS = Set.of(
            "minecraft:entity.cat.purr", "minecraft:entity.villager.yes",
            "minecraft:entity.player.levelup", "minecraft:entity.lightning_bolt.thunder",
            "minecraft:entity.creeper.primed", "minecraft:block.bell.use",
            "minecraft:entity.ghast.scream", "minecraft:entity.zombie.ambient",
            "minecraft:block.anvil.land", "minecraft:entity.player.burp",
            "minecraft:entity.enderman.scream", "minecraft:ui.toast.challenge_complete",
            "minecraft:entity.experience_orb.pickup", "minecraft:block.note_block.harp"
    );
    /** 可召唤成坐骑的生物：会飞的一律悬停，地面生物交给重力。 */
    private static final Set<String> MOUNT_ENTITIES = Set.of(
            "minecraft:wither", "minecraft:horse", "minecraft:camel", "minecraft:pig",
            "minecraft:strider", "minecraft:ravager", "minecraft:skeleton_horse",
            "minecraft:llama", "minecraft:donkey", "minecraft:mule"
    );
    /** 可召唤为已驯服宠物的生物。 */
    private static final Set<String> PET_ENTITIES = Set.of(
            "minecraft:wolf", "minecraft:cat", "minecraft:parrot", "minecraft:horse"
    );
    private static final Set<String> PARTICLE_TYPES = Set.of(
            "witch", "end_rod", "flame", "soul_fire_flame", "heart", "note", "portal",
            "electric_spark", "cherry_leaves", "totem_of_undying", "dragon_breath",
            "happy_villager", "firework", "glow"
    );
    private static final Map<String, Range> ATTRIBUTES = Map.of(            "minecraft:generic.movement_speed", new Range(0.01, 1.0),
            "minecraft:generic.jump_strength", new Range(0.0, 2.0),
            "minecraft:generic.safe_fall_distance", new Range(0.0, 20.0),
            "minecraft:generic.scale", new Range(0.0625, 4.0),
            "minecraft:generic.step_height", new Range(0.0, 2.0)
    );

    private ActionParameterValidator() {
    }

    /** Validates exact parameter keys, enum/string whitelists, and numeric ranges. */
    public static void validate(ActionDefinition action) {
        if (action == null) {
            throw new IllegalArgumentException("action must not be null");
        }
        if (action.executor() == null) {
            throw new IllegalArgumentException("Unknown or missing executor");
        }
        Map<String, JsonElement> parameters = action.parameters();

        switch (action.executor()) {
            case GIVE -> {
                keys(action, parameters, "item", "count");
                identifier(string(parameters, "item"), "item");
                integer(parameters, "count", 1, 64);
            }
            case EFFECT -> {
                keys(action, parameters, "effect", "durationSeconds", "amplifier");
                whitelist(string(parameters, "effect"), EFFECTS, "effect");
                integer(parameters, "durationSeconds", 1,
                        action.alignment() == ActionDefinition.Alignment.BAD ? 60 : 120);
                integer(parameters, "amplifier", 0, 3);
            }
            case DROP_EQUIPMENT -> {
                keys(action, parameters, "mode");
                whitelist(string(parameters, "mode"), Set.of("HANDS", "RANDOM", "ARMOR", "ALL"), "mode");
            }
            case SCATTER_INVENTORY -> {
                keys(action, parameters, "count");
                integer(parameters, "count", 1, 8);
            }
            case SHUFFLE_INVENTORY, KILL -> keys(action, parameters);
            case TELEPORT -> {
                keys(action, parameters, "mode");
                whitelist(string(parameters, "mode"),
                        Set.of("HIGH", "RANDOM_NEARBY", "SMALL_SKY", "SWAP_PLAYERS"), "mode");
            }
            case SUMMON -> {
                keys(action, parameters, "entity", "count", "radius");
                whitelist(string(parameters, "entity"), SUMMONABLE_ENTITIES, "entity");
                integer(parameters, "count", 1, 12);
                integer(parameters, "radius", 1, 8);
            }
            case XP -> {
                keys(action, parameters, "levels");
                integer(parameters, "levels", -5, 20);
            }
            case HEAL -> {
                keys(action, parameters, "amount");
                number(parameters, "amount", 0.5, 40.0);
            }
            case FEED -> {
                keys(action, parameters, "amount");
                integer(parameters, "amount", 1, 20);
            }
            case REPAIR -> {
                keys(action, parameters, "amount");
                integer(parameters, "amount", 1, 1000);
            }
            case SOUND -> {
                keys(action, parameters, "sound");
                whitelist(string(parameters, "sound"), SOUNDS, "sound");
            }
            case ANNOUNCE -> {
                keys(action, parameters, "text");
                String text = string(parameters, "text");
                if (text.isBlank() || text.length() > 512) {
                    throw invalid(action, "text must contain 1-512 non-blank characters");
                }
            }
            case WEATHER -> {
                keys(action, parameters, "weather", "durationSeconds");
                whitelist(string(parameters, "weather"), Set.of("clear", "rain", "thunder"), "weather");
                integer(parameters, "durationSeconds", 30, 90);
            }
            case TIME -> {
                keys(action, parameters, "time");
                whitelist(string(parameters, "time"),
                        Set.of("sunrise", "midnight", "noon", "day", "dusk"), "time");
            }
            case ATTRIBUTE -> {
                keys(action, parameters, "attribute", "value", "durationSeconds");
                String attribute = string(parameters, "attribute");
                Range range = ATTRIBUTES.get(attribute);
                if (range == null) {
                    throw invalid(action, "attribute is not whitelisted: " + attribute);
                }
                number(parameters, "value", range.minimum(), range.maximum());
                // 体型类按"一两分钟"给足时限；上限 120 秒，到期仍会写回原值
                integer(parameters, "durationSeconds", 10, 120);
            }
            case CONTROLS -> {
                keys(action, parameters, "mode", "durationSeconds");
                whitelist(string(parameters, "mode"), Set.of("REVERSE"), "mode");
                integer(parameters, "durationSeconds", 15, 60);
            }
            case VELOCITY -> {
                keys(action, parameters, "vertical", "horizontal");
                number(parameters, "vertical", -0.2, 1.2);
                number(parameters, "horizontal", 0.0, 1.5);
            }
            case FIREWORK -> {
                keys(action, parameters, "count");
                integer(parameters, "count", 1, 8);
            }
            case TITLE -> {
                keys(action, parameters, "text", "subtitle", "seconds");
                String title = string(parameters, "text");
                if (title.isBlank() || title.length() > 64) {
                    throw invalid(action, "text must contain 1-64 non-blank characters");
                }
                if (string(parameters, "subtitle").length() > 64) {
                    throw invalid(action, "subtitle must be at most 64 characters");
                }
                integer(parameters, "seconds", 2, 8);
            }
            case HURT -> {
                keys(action, parameters, "amount");
                number(parameters, "amount", 0.5, 6.0);
            }
            case TELEPORT_RANDOM -> {
                keys(action, parameters, "radius");
                integer(parameters, "radius", 32, 400);
            }
            case MOUNT -> {
                keys(action, parameters, "entity", "seconds");
                whitelist(string(parameters, "entity"), MOUNT_ENTITIES, "entity");
                integer(parameters, "seconds", 15, 60);
            }
            case PARTICLE -> {
                keys(action, parameters, "type", "seconds");
                whitelist(string(parameters, "type"), PARTICLE_TYPES, "type");
                integer(parameters, "seconds", 3, 15);
            }
            case DROP_ITEMS -> {
                keys(action, parameters, "item", "count");
                identifier(string(parameters, "item"), "item");
                integer(parameters, "count", 1, 8);
            }
            case SUMMON_PET -> {
                keys(action, parameters, "entity", "count");
                whitelist(string(parameters, "entity"), PET_ENTITIES, "entity");
                integer(parameters, "count", 1, 3);
            }
            case TRANSFORM_ITEM -> {
                keys(action, parameters, "from", "to", "count");
                identifier(string(parameters, "from"), "from");
                identifier(string(parameters, "to"), "to");
                integer(parameters, "count", 1, 16);
            }
            case BOSSBAR -> {
                keys(action, parameters, "text", "seconds");
                String text = string(parameters, "text");
                if (text.isBlank() || text.length() > 64) {
                    throw invalid(action, "text must contain 1-64 non-blank characters");
                }
                integer(parameters, "seconds", 5, 30);
            }
            case RANDOM_EFFECT -> {
                keys(action, parameters, "seconds");
                integer(parameters, "seconds", 10, 40);
            }
        }
    }

    private static void keys(ActionDefinition action, Map<String, JsonElement> parameters, String... expected) {
        Set<String> expectedKeys = Set.of(expected);
        if (parameters == null || !parameters.keySet().equals(expectedKeys)) {
            throw invalid(action, "expected exactly parameters " + expectedKeys + " but got "
                    + (parameters == null ? "null" : parameters.keySet()));
        }
    }

    private static String string(Map<String, JsonElement> parameters, String key) {
        JsonElement element = parameters.get(key);
        if (element == null || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("Parameter " + key + " must be a string");
        }
        return element.getAsString();
    }

    private static int integer(Map<String, JsonElement> parameters, String key, int minimum, int maximum) {
        JsonElement element = parameters.get(key);
        if (element == null || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("Parameter " + key + " must be an integer");
        }
        final int value;
        try {
            value = new BigDecimal(element.getAsString()).intValueExact();
        } catch (ArithmeticException | NumberFormatException exception) {
            throw new IllegalArgumentException("Parameter " + key + " must be an exact 32-bit integer", exception);
        }
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException("Parameter " + key + " must be in [" + minimum + ", " + maximum + "]");
        }
        return value;
    }

    private static double number(Map<String, JsonElement> parameters, String key, double minimum, double maximum) {
        JsonElement element = parameters.get(key);
        if (element == null || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("Parameter " + key + " must be numeric");
        }
        final double value;
        try {
            value = Double.parseDouble(element.getAsString());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Parameter " + key + " must be numeric", exception);
        }
        if (!Double.isFinite(value) || value < minimum || value > maximum) {
            throw new IllegalArgumentException("Parameter " + key + " must be finite and in ["
                    + minimum + ", " + maximum + "]");
        }
        return value;
    }

    private static void identifier(String value, String key) {
        if (!IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException("Parameter " + key + " is not a valid resource identifier: " + value);
        }
    }

    private static void whitelist(String value, Set<String> allowed, String key) {
        if (!allowed.contains(value)) {
            throw new IllegalArgumentException("Parameter " + key + " is not whitelisted: " + value);
        }
    }

    private static IllegalArgumentException invalid(ActionDefinition action, String message) {
        return new IllegalArgumentException("Action " + action.id() + ": " + message);
    }

    private record Range(double minimum, double maximum) {
    }
}
