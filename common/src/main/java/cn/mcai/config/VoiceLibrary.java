package cn.mcai.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 扫描一个模型目录，找出所有“GPT 权重 + SoVITS 权重 + 参考音频”齐全的音色。
 *
 * <p>目录结构沿用 GPT-SoVITS 的常见放置方式：某个角色目录下同时有
 * {@code *.ckpt}、{@code *.pth} 和参考音频（wav/mp3/flac）。</p>
 *
 * <p>扫哪个目录由调用方决定：配置里用户选定的 {@code tts.voiceRoot}。
 * 没选目录就不会调用这里，程序不会去猜任何人的桌面。</p>
 */
public final class VoiceLibrary {
    private static final int MAX_DEPTH = 5;
    private static final int MAX_VOICES = 24;
    private static final Logger LOGGER = LoggerFactory.getLogger("mcai-voice");

    private VoiceLibrary() {
    }

    /** 扫描目录，返回可用的音色；任何异常都退化为空列表，不影响主流程。 */
    public static List<TtsVoice> scan(Path root) {
        if (root == null || !Files.isDirectory(root)) {
            return List.of();
        }
        List<TtsVoice> found = new ArrayList<>();
        Set<String> names = new LinkedHashSet<>();
        try (Stream<Path> dirs = Files.walk(root, MAX_DEPTH)) {
            List<Path> candidates = dirs.filter(Files::isDirectory).toList();
            for (Path dir : candidates) {
                TtsVoice voice = readPack(dir);
                if (voice == null) {
                    continue;
                }
                String unique = dedupe(voice.name(), names);
                found.add(unique.equals(voice.name()) ? voice : new TtsVoice(unique,
                        voice.gptWeights(), voice.sovitsWeights(),
                        voice.refAudioPath(), voice.promptText()));
                if (found.size() >= MAX_VOICES) {
                    break;
                }
            }
        } catch (IOException | RuntimeException exception) {
            LOGGER.warn("扫描音色目录失败：{}", exception.getMessage());
            return List.of();
        }
        found.sort(Comparator
                .comparing((TtsVoice voice) -> !voice.refAudioPath().equals(TtsSettings.DEFAULT_REF_AUDIO))
                .thenComparing(TtsVoice::name));
        return List.copyOf(found);
    }

    private static String dedupe(String name, Set<String> used) {
        String unique = name;
        int index = 2;
        while (!used.add(unique.toLowerCase(Locale.ROOT))) {
            unique = name + " " + index++;
        }
        return unique;
    }

    private static TtsVoice readPack(Path dir) {
        String ckpt = null;
        String pth = null;
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.toList()) {
                String lower = file.getFileName().toString().toLowerCase(Locale.ROOT);
                if (ckpt == null && lower.endsWith(".ckpt")) {
                    ckpt = path(file);
                } else if (pth == null && lower.endsWith(".pth")) {
                    pth = path(file);
                }
            }
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
        if (ckpt == null || pth == null) {
            return null;
        }
        Path refAudio = findReferenceAudio(dir);
        if (refAudio == null) {
            return null;
        }
        String promptText = promptFromFileName(refAudio.getFileName().toString());
        if (promptText.isBlank()) {
            return null;
        }
        return new TtsVoice(displayName(dir.getFileName().toString()),
                ckpt, pth, path(refAudio), promptText);
    }

    /** 优先 reference_audios 下的【默认】/【中立】音频，其次同目录任意 wav。 */
    private static Path findReferenceAudio(Path dir) {
        Path refRoot = dir.resolve("reference_audios");
        List<Path> wavs = listWavs(Files.isDirectory(refRoot) ? refRoot : dir);
        if (wavs.isEmpty()) {
            return null;
        }
        List<String> preferred = List.of("默认", "中立");
        for (String keyword : preferred) {
            for (Path wav : wavs) {
                if (wav.getFileName().toString().contains(keyword)) {
                    return wav;
                }
            }
        }
        return wavs.get(0);
    }

    private static List<Path> listWavs(Path root) {
        try (Stream<Path> files = Files.walk(root, 3)) {
            return files
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".wav"))
                    .sorted()
                    .toList();
        } catch (IOException | RuntimeException ignored) {
            return List.of();
        }
    }

    /** 从参考音频文件名还原朗读文本：去掉开头的【情绪】标记与扩展名。 */
    public static String promptFromFileName(String fileName) {
        if (fileName == null) {
            return "";
        }
        String text = fileName;
        int dot = text.lastIndexOf('.');
        if (dot > 0) {
            text = text.substring(0, dot);
        }
        text = text.strip();
        while (text.startsWith("【") && text.contains("】")) {
            text = text.substring(text.indexOf('】') + 1).strip();
        }
        return text;
    }

    private static String displayName(String directoryName) {
        String name = directoryName.strip();
        // 去掉 “[中文] ” 这类前缀，面板上更短
        while (name.startsWith("[") && name.contains("]")) {
            name = name.substring(name.indexOf(']') + 1).strip();
        }
        if (name.endsWith("_ZH")) {
            name = name.substring(0, name.length() - 3);
        }
        if (name.isBlank()) {
            name = directoryName.strip();
        }
        return name.length() > 12 ? name.substring(0, 12) : name;
    }

    private static String path(Path path) {
        return path.toAbsolutePath().toString().replace('\\', '/');
    }
}
