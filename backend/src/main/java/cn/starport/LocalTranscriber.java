package cn.starport;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.vosk.Model;
import org.vosk.Recognizer;

import static cn.starport.StudioService.require;

@Service
class LocalTranscriber {
    private final Path modelFolder;
    private final ObjectMapper json;
    private Model model;

    LocalTranscriber(@Value("${studio.vosk-model}") String directory, ObjectMapper json) {
        modelFolder = Path.of(directory);
        this.json = json;
    }

    boolean available() { return Files.isRegularFile(modelFolder.resolve("am/final.mdl")); }

    String transcribe(byte[] data) {
        if (!available()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "本地中文语音模型未安装。");
        try (var input = AudioSystem.getAudioInputStream(new ByteArrayInputStream(data))) {
            AudioFormat format = input.getFormat();
            require(format.getEncoding().equals(AudioFormat.Encoding.PCM_SIGNED) && format.getSampleSizeInBits() == 16
                && format.getChannels() == 1 && format.getSampleRate() == 16000 && !format.isBigEndian(),
                "本地语音需转换为 16 kHz、单声道的 WAV。");
            try (var recognizer = new Recognizer(model(), 16000)) {
                var text = new StringBuilder();
                byte[] buffer = new byte[4096];
                for (int count; (count = input.read(buffer)) > 0;) {
                    if (recognizer.acceptWaveForm(buffer, count)) text.append(segment(recognizer.getResult()));
                }
                text.append(segment(recognizer.getFinalResult()));
                return text.toString().strip().replace("激光舱", "极光舱").replace("极光仓", "极光舱");
            }
        } catch (ResponseStatusException error) {
            throw error;
        } catch (javax.sound.sampled.UnsupportedAudioFileException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不能读取这段录音。");
        } catch (Exception | LinkageError error) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "本地语音转写初始化失败，请查看后端日志。", error);
        }
    }

    private String segment(String result) throws java.io.IOException {
        return json.readTree(result).path("text").asText("").replace(" ", "");
    }

    private synchronized Model model() throws java.io.IOException {
        if (model == null) model = new Model(modelFolder.toString());
        return model;
    }

    @PreDestroy
    synchronized void close() {
        if (model != null) model.close();
    }
}
