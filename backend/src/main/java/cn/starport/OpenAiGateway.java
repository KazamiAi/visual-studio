package cn.starport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import static cn.starport.StudioService.require;
import static cn.starport.StudioTypes.*;

@Service
class OpenAiGateway {
    private static final Logger log = LoggerFactory.getLogger(OpenAiGateway.class);
    private final RestClient client;
    private final ObjectMapper json;
    private final AssetService assets;
    private final boolean enabled;
    private final String realtimeModel;
    private final String imageModel;
    private final String transcribeModel;

    OpenAiGateway(ObjectMapper json, AssetService assets,
                  @Value("${studio.openai-key}") String key,
                  @Value("${studio.realtime-model}") String realtimeModel,
                  @Value("${studio.image-model}") String imageModel,
                  @Value("${studio.transcribe-model}") String transcribeModel) {
        this.json = json;
        this.assets = assets;
        this.realtimeModel = realtimeModel;
        this.imageModel = imageModel;
        this.transcribeModel = transcribeModel;
        this.enabled = !key.isBlank();
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(12)).build());
        factory.setReadTimeout(Duration.ofSeconds(120));
        client = RestClient.builder().baseUrl("https://api.openai.com/v1")
            .requestFactory(factory).defaultHeaders(headers -> {
                if (enabled) headers.setBearerAuth(key.strip());
            }).build();
    }

    boolean enabled() { return enabled; }

    String connect(RealtimeOffer offer, Voice voice, CharacterProfile profile) {
        needKey();
        require(offer != null && offer.sdp() != null && offer.sdp().length() < 64_000 && offer.sdp().startsWith("v=0"), "语音会话请求无效。");
        String instructions = offer.preview()
            ? "你负责角色试音。只朗读用户给你的句子，不加其他内容。中文。语气：" + voice.style()
            : "你是原创科幻展台的角色 " + profile.name() + "，身份：" + profile.title()
              + "。开场：" + profile.greeting() + "。展台设定：" + profile.lore() + "。语气：" + voice.style()
              + "。用简洁中文。需要用微笑或惊讶表情时先调用 set_expression；"
              + "每轮最多调用一次。收到工具确认后直接说出回答。保持设定，不确定时坦诚说明。";
        var session = new java.util.LinkedHashMap<String, Object>();
        session.put("type", "realtime");
        session.put("model", realtimeModel);
        session.put("output_modalities", List.of(offer.preview() ? "audio" : "text"));
        session.put("instructions", instructions);
        var input = new java.util.LinkedHashMap<String, Object>();
        if (offer.preview()) {
            input.put("turn_detection", null);
        } else {
            input.put("transcription", Map.of("model", transcribeModel, "language", "zh"));
            input.put("turn_detection", Map.of("type", "server_vad", "interrupt_response", true, "create_response", true));
        }
        if (offer.preview()) {
            String timbre = voice.timbre().equals("mist") ? "marin" : voice.timbre();
            session.put("audio", Map.of("input", input, "output",
                Map.of("voice", timbre, "speed", Math.clamp(voice.speed(), .7, 1.4))));
        } else {
            session.put("audio", Map.of("input", input));
        }
        if (!offer.preview()) {
            session.put("tools", List.of(Map.of(
                "type", "function", "name", "set_expression", "description", "为本轮角色回复设置立绘表情。",
                "parameters", Map.of(
                    "type", "object", "properties", Map.of("expression", Map.of("type", "string",
                    "enum", List.of("neutral", "smile", "surprise"))), "required", List.of("expression"), "additionalProperties", false))));
        }
        var form = new MultipartBodyBuilder();
        form.part("sdp", offer.sdp(), MediaType.parseMediaType("application/sdp"));
        form.part("session", json.valueToTree(session).toString(), MediaType.APPLICATION_JSON);
        String answer = request(() -> client.post().uri("/realtime/calls")
            .contentType(MediaType.MULTIPART_FORM_DATA).body(form.build()).retrieve().body(String.class), "建立语音会话");
        if (answer == null || !answer.startsWith("v=0")) throw upstream("语音服务返回了无效的会话。");
        return answer;
    }

    String transcribe(String extension, byte[] data) {
        needKey();
        var form = new MultipartBodyBuilder();
        form.part("model", transcribeModel);
        form.part("language", "zh");
        form.part("file", data, extension.equals("wav") ? MediaType.parseMediaType("audio/wav") : MediaType.parseMediaType("audio/mpeg"))
            .filename("utterance." + extension);
        var response = request(() -> client.post().uri("/audio/transcriptions").contentType(MediaType.MULTIPART_FORM_DATA)
            .body(form.build()).retrieve().body(JsonNode.class), "转写录音");
        return response == null ? "" : response.path("text").asText("").strip();
    }

    Portrait generate(String description, String referenceId) throws IOException {
        needKey();
        String direction = StudioService.requiredText(description, 600, "形象描述");
        assets.verifyImage(referenceId, true);
        String prompt = "Design an original adult ACG anime character for a sci-fi museum guide. Centered chest-up portrait, front-facing, transparent background, "
            + "body and whole head in frame, visually clean and no written text. Calm neutral expression. Character design: " + direction;
        byte[] neutral = referenceId == null
            ? imageBytes(request(() -> client.post().uri("/images/generations").contentType(MediaType.APPLICATION_JSON).body(Map.of(
                "model", imageModel, "prompt", prompt, "size", "1024x1536", "quality", "medium",
                "n", 1, "background", "transparent", "output_format", "png")).retrieve().body(JsonNode.class), "生成立绘")
                )
            : edit(prompt + " Use the submitted image as the character design reference, preserving identity.", assets.contents(referenceId), assets.media(referenceId));
        byte[] smile;
        byte[] surprise;
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var smileTask = executor.submit(() -> edit("Change only the same character's facial expression to a warm gentle smile.", neutral, MediaType.IMAGE_PNG));
            var surpriseTask = executor.submit(() -> edit("Change only the same character's facial expression to mild surprise, with widened eyes and slightly open mouth.", neutral, MediaType.IMAGE_PNG));
            smile = smileTask.get();
            surprise = surpriseTask.get();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw upstream("立绘生成已中止，请重试。");
        } catch (java.util.concurrent.ExecutionException error) {
            if (error.getCause() instanceof ResponseStatusException failure) throw failure;
            throw upstream("无法生成表情立绘，请重试。");
        }
        return new Portrait(direction, referenceId, assets.storeImage(neutral).id(),
            assets.storeImage(smile).id(), assets.storeImage(surprise).id());
    }

    private byte[] edit(String prompt, byte[] bytes, MediaType type) {
        var form = new MultipartBodyBuilder();
        form.part("model", imageModel);
        form.part("prompt", prompt + " Keep framing, torso, outfit, colors, hairstyle and pose fixed. Output transparent background with no text.");
        form.part("size", "1024x1536");
        form.part("quality", "medium");
        form.part("background", "transparent");
        form.part("output_format", "png");
        form.part("image[]", bytes, type).filename(type.equals(MediaType.IMAGE_JPEG) ? "reference.jpg" : "reference.png");
        return imageBytes(request(() -> client.post().uri("/images/edits").contentType(MediaType.MULTIPART_FORM_DATA)
            .body(form.build()).retrieve().body(JsonNode.class), "编辑立绘"));
    }

    private byte[] imageBytes(JsonNode answer) {
        if (answer != null && answer.path("data").path(0).path("b64_json").isTextual()) {
            try { return Base64.getDecoder().decode(answer.path("data").path(0).path("b64_json").asText()); }
            catch (IllegalArgumentException malformed) { log.warn("OpenAI returned an invalid PNG payload"); }
        }
        throw upstream("图像服务没有返回可用的图片。");
    }

    private void needKey() {
        if (!enabled) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "服务器没有配置 OpenAI API 密钥。");
    }

    private <T> T request(java.util.function.Supplier<T> call, String action) {
        try {
            return call.get();
        } catch (RestClientResponseException error) {
            var responseHeaders = error.getResponseHeaders();
            String requestId = responseHeaders == null ? null : responseHeaders.getFirst("x-request-id");
            int status = error.getStatusCode().value();
            log.warn("OpenAI operation={} status={} requestId={}", action, status, requestId);
            throw upstream(action + "失败（OpenAI HTTP " + status + "）。请检查模型权限、额度或网络。");
        } catch (RestClientException cause) {
            log.warn("OpenAI operation={} transport={}", action, cause.getClass().getSimpleName());
            throw upstream(action + "时无法连接 OpenAI，请检查网络。");
        }
    }

    private ResponseStatusException upstream(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, detail);
    }
}
