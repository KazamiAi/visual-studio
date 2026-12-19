package cn.starport;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import static cn.starport.StudioTypes.*;

@Service
class LocalSpeech {
    private record Worker(Process process, BufferedWriter input, BufferedReader output) {}
    private record Job(SpeechRequest request, String output) {}
    private final Path runtime;
    private final Path script;
    private final ObjectMapper json;
    private final Semaphore slots = new Semaphore(1, true);
    private Worker worker;

    LocalSpeech(@Value("${studio.speech-dir}") String runtime, ObjectMapper json) throws IOException {
        this.runtime = Path.of(runtime).toAbsolutePath();
        this.json = json;
        this.script = Files.createTempFile("starport-speech-", ".cjs");
        try (var code = LocalSpeech.class.getResourceAsStream("/synthesize.cjs")) {
            Files.copy(code, script, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    SpeechCapabilities capabilities() {
        boolean available = Files.isRegularFile(runtime.resolve("model/model.onnx"))
            && Files.isRegularFile(runtime.resolve("model/lexicon.txt"))
            && Files.isRegularFile(runtime.resolve("model/tokens.txt"))
            && Files.isRegularFile(runtime.resolve("model/date.fst"))
            && Files.isRegularFile(runtime.resolve("model/phone.fst"))
            && Files.isRegularFile(runtime.resolve("model/number.fst"))
            && Files.isDirectory(runtime.resolve("node_modules/sherpa-onnx-node"))
            && Files.isRegularFile(runtime.resolve("node_modules/@ffmpeg-installer/win32-x64/ffmpeg.exe"));
        return new SpeechCapabilities(available ? "vits" : "browser", available);
    }

    @EventListener(ApplicationReadyEvent.class)
    void warm() {
        if (!capabilities().stability()) return;
        try { worker(); }
        catch (IOException error) { LoggerFactory.getLogger(LocalSpeech.class).warn("Cannot start local TTS", error); }
    }

    private synchronized Worker worker() throws IOException {
        if (worker == null || !worker.process().isAlive()) {
            stopWorker();
            var process = new ProcessBuilder("node", script.toString(), runtime.toString())
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
            worker = new Worker(process, process.outputWriter(StandardCharsets.UTF_8), process.inputReader(StandardCharsets.UTF_8));
        }
        return worker;
    }

    byte[] synthesize(SpeechRequest request) {
        if (!capabilities().stability()) throw failure(HttpStatus.SERVICE_UNAVAILABLE, "本地语音模型尚未安装。");
        boolean locked = false;
        Path output = null;
        try {
            locked = slots.tryAcquire(3, TimeUnit.SECONDS);
            if (!locked) throw failure(HttpStatus.TOO_MANY_REQUESTS, "本地语音模型正在忙，请稍后再试。");
            output = Files.createTempFile("starport-speech-", ".wav");
            Worker speech = worker();
            speech.input().write(json.writeValueAsString(new Job(request, output.toString())));
            speech.input().newLine();
            speech.input().flush();
            var result = new FutureTask<>(() -> readStatus(speech.output()));
            Thread.ofVirtual().start(result);
            if (!"starport:ok".equals(result.get(40, TimeUnit.SECONDS)) || Files.size(output) < 45) {
                throw failure(HttpStatus.UNPROCESSABLE_ENTITY, "这段文字无法合成为语音，请调整台词后重试。");
            }
            return Files.readAllBytes(output);
        } catch (TimeoutException error) {
            stopWorker();
            throw failure(HttpStatus.GATEWAY_TIMEOUT, "语音生成超时。");
        } catch (IOException | ExecutionException error) {
            stopWorker();
            LoggerFactory.getLogger(LocalSpeech.class).warn("Cannot run local TTS", error);
            throw failure(HttpStatus.SERVICE_UNAVAILABLE, "本地语音模型暂不可用。");
        } catch (InterruptedException error) {
            if (locked) stopWorker();
            Thread.currentThread().interrupt();
            throw failure(HttpStatus.SERVICE_UNAVAILABLE, "语音生成已中断。");
        } finally {
            delete(output);
            if (output != null) delete(Path.of(output + ".processed.wav"));
            if (locked) slots.release();
        }
    }

    private static String readStatus(BufferedReader reader) throws IOException {
        for (String line; (line = reader.readLine()) != null;) {
            if (line.equals("starport:ok") || line.equals("starport:error")) return line;
        }
        throw new IOException("Local TTS process exited");
    }

    private synchronized void stopWorker() {
        if (worker == null) return;
        Process process = worker.process();
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        worker = null;
    }

    private static ResponseStatusException failure(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }

    private static void delete(Path file) {
        if (file == null) return;
        try { Files.deleteIfExists(file); }
        catch (IOException error) { file.toFile().deleteOnExit(); }
    }

    @PreDestroy
    void close() { stopWorker(); delete(script); }
}
