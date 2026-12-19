package cn.starport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipInputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import static cn.starport.StudioService.require;

@Service
class Live2dModels {
    private static final int PACKAGE_LIMIT = 32 * 1024 * 1024;
    private static final int TOTAL_LIMIT = 64 * 1024 * 1024;
    private static final int FILE_LIMIT = 20 * 1024 * 1024;
    private final Path storage;
    private final Path runtime;
    private final ObjectMapper json;

    record Model(String id, String filename, String url) {}

    Live2dModels(@Value("${studio.assets}") String assets, @Value("${studio.cubism-dir}") String runtime,
                 ObjectMapper json) throws IOException {
        this.storage = Files.createDirectories(Path.of(assets).toAbsolutePath().resolve("live2d"));
        this.runtime = Path.of(runtime).toAbsolutePath();
        this.json = json;
    }

    FileSystemResource core() { return resource(runtime.resolve("live2dcubismcore-05.min.js")); }

    Model model(String id) throws IOException {
        Path folder = folder(id);
        String file = "demo".equals(id) ? "Haru.model3.json" : Files.readString(readable(folder.resolve("manifest.path")));
        readable(folder.resolve(file));
        String name = "demo".equals(id) ? "Haru" : Path.of(file).getFileName().toString().replaceFirst("(?i)\\.model3\\.json$", "");
        return new Model(id, name, "/api/live2d/" + id + "/files/" + file);
    }

    FileSystemResource file(String id, String path) {
        String relative = safeName(path.startsWith("/") ? path.substring(1) : path);
        require(isModelFile(relative), "请选择受支持的 Cubism 文件。");
        return resource(folder(id).resolve(relative));
    }

    void verify(String id) {
        if (id == null || "demo".equals(id)) return;
        readable(folder(id).resolve("manifest.path"));
    }

    Model store(MultipartFile upload) throws IOException {
        require(upload != null && !upload.isEmpty() && upload.getSize() <= PACKAGE_LIMIT, "请选择不超过 32 MB 的 Live2D ZIP。");
        String id = UUID.randomUUID().toString();
        Path temp = Files.createTempDirectory(storage, ".upload-");
        try {
            String manifest = unpack(upload, temp);
            validate(temp, manifest);
            Files.writeString(temp.resolve("manifest.path"), manifest);
            Files.move(temp, storage.resolve(id), StandardCopyOption.ATOMIC_MOVE);
            return model(id);
        } finally {
            if (Files.exists(temp)) {
                try (var walk = Files.walk(temp)) {
                    for (Path entry : walk.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(entry);
                }
            }
        }
    }

    private String unpack(MultipartFile upload, Path folder) throws IOException {
        String manifest = null;
        int total = 0;
        Set<String> entries = new HashSet<>();
        try (var zip = new ZipInputStream(upload.getInputStream())) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                require(entries.size() < 256, "模型包最多支持 256 个条目。");
                String raw = entry.getName();
                String name = safeName(entry.isDirectory() && raw.endsWith("/") ? raw.substring(0, raw.length() - 1) : raw);
                require(entries.add(name.toLowerCase(Locale.ROOT)), "模型包包含重复文件。");
                if (entry.isDirectory()) continue;
                byte[] data = zip.readNBytes(Math.min(FILE_LIMIT, TOTAL_LIMIT - total) + 1);
                total += data.length;
                require(data.length <= FILE_LIMIT && total <= TOTAL_LIMIT, "解压后的模型包超出大小限制。");
                if (!isModelFile(name) || name.startsWith("__MACOSX/") || Path.of(name).getFileName().toString().startsWith("._")) continue;
                Path file = folder.resolve(name);
                Files.createDirectories(file.getParent());
                Files.write(file, data);
                if (name.toLowerCase(Locale.ROOT).endsWith(".model3.json")) {
                    require(manifest == null, "每个 ZIP 只可包含一个 .model3.json。");
                    manifest = name;
                }
            }
        } catch (java.util.zip.ZipException | IllegalArgumentException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无法读取此 ZIP 文件。");
        }
        require(manifest != null, "ZIP 中没有找到 .model3.json。");
        return manifest;
    }

    private void validate(Path folder, String manifest) throws IOException {
        Path base = folder.resolve(manifest).getParent();
        JsonNode model;
        try { model = json.readTree(folder.resolve(manifest).toFile()); }
        catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cubism 模型清单格式无效。");
        }
        require(model != null && model.path("Version").asInt() == 3, "需要 Cubism .model3.json 模型。");
        JsonNode refs = model.path("FileReferences");
        String moc = checkRef(base, refs.path("Moc"), ".moc3");
        require(Files.size(base.resolve(moc)) > 4, "MOC3 模型为空。");
        try (var input = Files.newInputStream(base.resolve(moc))) {
            require(java.util.Arrays.equals(input.readNBytes(4), new byte[]{'M', 'O', 'C', '3'}), "MOC3 模型格式无效。");
        }
        require(refs.path("Textures").isArray() && !refs.path("Textures").isEmpty(), "模型需要至少一张贴图。");
        for (JsonNode item : refs.path("Textures")) checkRef(base, item, ".png");
        for (String key : Set.of("Physics", "Pose", "UserData", "DisplayInfo")) {
            if (refs.hasNonNull(key)) checkRef(base, refs.path(key), ".json");
        }
        for (JsonNode expression : refs.path("Expressions")) checkRef(base, expression.path("File"), ".exp3.json");
        for (JsonNode group : refs.path("Motions")) {
            for (JsonNode motion : group) {
                checkRef(base, motion.path("File"), ".motion3.json");
                if (motion.hasNonNull("Sound")) {
                    String sound = motion.path("Sound").asText();
                    checkRef(base, motion.path("Sound"), sound.toLowerCase(Locale.ROOT).endsWith(".wav") ? ".wav" : ".mp3");
                }
            }
        }
    }

    private String checkRef(Path base, JsonNode value, String extension) {
        String name = safeName(value.asText());
        require(name.toLowerCase(Locale.ROOT).endsWith(extension) && Files.isRegularFile(base.resolve(name)),
            "模型素材缺失或格式有误：" + name);
        return name;
    }

    private static String safeName(String name) {
        require(name.length() <= 300 && name.matches("[\\p{L}\\p{N}_. -]+(?:/[\\p{L}\\p{N}_. -]+)*"), "模型素材路径无效。");
        for (String part : name.split("/")) {
            require(!part.equals(".") && !part.equals("..") && !part.endsWith(".") && part.equals(part.strip()), "模型素材路径无效。");
        }
        return name;
    }

    private static boolean isModelFile(String name) {
        return name.toLowerCase(Locale.ROOT).matches(".*\\.(moc3|json|png|wav|mp3)$");
    }

    private Path folder(String id) {
        if ("demo".equals(id)) return runtime.resolve("demo");
        if (!id.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到此 Live2D 模型。");
        }
        return storage.resolve(id);
    }

    private static FileSystemResource resource(Path path) { return new FileSystemResource(readable(path)); }
    private static Path readable(Path path) {
        if (!Files.isRegularFile(path)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到对应的 Live2D 素材。");
        return path;
    }
}
