package cn.starport;

import cn.starport.StudioTypes.Asset;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import static cn.starport.StudioService.require;

@Service
class AssetService {
    private static final int LIMIT = 10 * 1024 * 1024;
    private final Path folder;

    AssetService(@Value("${studio.assets}") String directory) throws IOException {
        folder = Path.of(directory).toAbsolutePath().normalize();
        Files.createDirectories(folder);
    }

    Asset storeImage(byte[] data) throws IOException {
        return store(data, imageType(data));
    }

    Asset storeAudio(byte[] data) throws IOException {
        return store(data, audioType(data));
    }

    private Asset store(byte[] data, String type) throws IOException {
        String id = UUID.randomUUID() + "." + type;
        Files.write(folder.resolve(id), data, StandardOpenOption.CREATE_NEW);
        return new Asset(id, "/api/assets/" + id);
    }

    byte[] contents(String id) throws IOException {
        return Files.readAllBytes(resolve(id));
    }

    FileSystemResource resource(String id) {
        return new FileSystemResource(resolve(id));
    }

    MediaType media(String id) {
        String extension = id.substring(id.lastIndexOf('.') + 1);
        return switch (extension) {
            case "png" -> MediaType.IMAGE_PNG;
            case "jpg" -> MediaType.IMAGE_JPEG;
            case "wav" -> MediaType.parseMediaType("audio/wav");
            case "mp3" -> MediaType.parseMediaType("audio/mpeg");
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        };
    }

    void verifyImage(String id, boolean optional) {
        if (id == null && optional) return;
        require(id != null && (id.endsWith(".png") || id.endsWith(".jpg")), "请选择已上传的图像。");
        resolve(id);
    }

    void verifyAudio(String id, boolean optional) {
        if (id == null && optional) return;
        require(id != null && (id.endsWith(".mp3") || id.endsWith(".wav")), "请选择已上传的参考音频。");
        resolve(id);
    }

    private Path resolve(String id) {
        if (!id.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.(png|jpg|wav|mp3)")) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到这份素材。");
        }
        Path path = folder.resolve(id);
        if (!Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到这份素材。");
        }
        return path;
    }

    static byte[] contents(MultipartFile file) throws IOException {
        require(file != null && !file.isEmpty() && file.getSize() <= LIMIT, "请选择 10 MB 以内的有效文件。");
        return file.getBytes();
    }

    static String audioType(byte[] bytes) {
        if (bytes.length >= 44 && matches(bytes, 0, "RIFF") && matches(bytes, 8, "WAVE")) return "wav";
        if (bytes.length >= 4 && (matches(bytes, 0, "ID3") || ((bytes[0] & 0xff) == 0xff && (bytes[1] & 0xe0) == 0xe0))) return "mp3";
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "音频需为 WAV 或 MP3。");
    }

    static String imageType(byte[] bytes) throws IOException {
        require(bytes.length > 0 && bytes.length <= LIMIT, "图像需小于 10 MB。");
        try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            require(readers.hasNext(), "图像需为 PNG 或 JPEG。");
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String type = reader.getFormatName().toLowerCase(Locale.ROOT);
                require(type.equals("png") || type.equals("jpeg"), "图像需为 PNG 或 JPEG。");
                require(reader.getWidth(0) <= 4096 && reader.getHeight(0) <= 4096, "图像边长不能超过 4096 像素。");
                return type.equals("jpeg") ? "jpg" : "png";
            } finally { reader.dispose(); }
        } catch (javax.imageio.IIOException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图像损坏，无法读取。");
        }
    }

    private static boolean matches(byte[] bytes, int start, String name) {
        for (int i = 0; i < name.length(); i++) if (bytes[start + i] != name.charAt(i)) return false;
        return true;
    }
}
