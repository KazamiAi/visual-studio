package cn.starport;

import java.io.IOException;
import java.time.Duration;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import static cn.starport.AssetService.contents;
import static cn.starport.StudioService.require;
import static cn.starport.StudioTypes.*;

@RestController
@RequestMapping("/api")
class StudioController {
    private final StudioService studio;
    private final AssetService assets;
    private final OpenAiGateway openAi;
    private final LocalTranscriber local;
    private final LocalSpeech speech;
    private final Live2dModels live2d;

    StudioController(StudioService studio, AssetService assets, OpenAiGateway openAi, LocalTranscriber local,
                     LocalSpeech speech, Live2dModels live2d) {
        this.studio = studio;
        this.assets = assets;
        this.openAi = openAi;
        this.local = local;
        this.speech = speech;
        this.live2d = live2d;
    }

    @GetMapping("/studio")
    StudioView studio() { return studio.view(openAi.enabled() ? "openai" : "local", openAi.enabled() || local.available(), speech.capabilities()); }

    @PostMapping(value = "/voice/synthesize", produces = "audio/wav")
    ResponseEntity<byte[]> synthesize(@RequestBody SpeechRequest request) {
        String text = StudioService.requiredText(request.text(), 800, "合成台词");
        Voice voice = request.voice() == null ? studio.realtimeSettings().voice() : studio.validVoice(request.voice());
        String expression = request.expression();
        if (!"smile".equals(expression) && !"surprise".equals(expression)) expression = "neutral";
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("audio/wav")).cacheControl(CacheControl.noStore())
            .body(speech.synthesize(new SpeechRequest(text, voice, expression)));
    }

    @PutMapping("/character")
    CharacterProfile character(@RequestBody CharacterProfile profile) { return studio.saveCharacter(profile); }

    @PutMapping("/portrait")
    Portrait portrait(@RequestBody Portrait portrait) { return studio.savePortrait(portrait); }

    @PutMapping("/voice/draft")
    Voice draft(@RequestBody Voice voice) { return studio.saveDraft(voice); }

    @PostMapping("/voice/publish")
    Version publish(@RequestBody Voice voice) { return studio.publish(voice); }

    @PostMapping("/voice/versions/{id}/restore")
    Version restore(@PathVariable long id) { return studio.restore(id); }

    @PostMapping("/assets/image")
    Asset uploadImage(@RequestParam MultipartFile file) throws IOException { return assets.storeImage(contents(file)); }

    @PostMapping("/assets/audio")
    Asset uploadAudio(@RequestParam MultipartFile file) throws IOException { return assets.storeAudio(contents(file)); }

    @PostMapping("/live2d")
    Live2dModels.Model uploadLive2d(@RequestParam MultipartFile file) throws IOException { return live2d.store(file); }

    @GetMapping("/live2d/core.js")
    ResponseEntity<Resource> live2dCore() {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/javascript"))
            .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate()).body(live2d.core());
    }

    @GetMapping("/live2d/{id}")
    Live2dModels.Model live2dModel(@PathVariable String id) throws IOException { return live2d.model(id); }

    @GetMapping("/live2d/{id}/files/{*file}")
    ResponseEntity<Resource> live2dFile(@PathVariable String id, @PathVariable String file) {
        Resource resource = live2d.file(id, file);
        MediaType type = org.springframework.http.MediaTypeFactory.getMediaType(resource).orElse(MediaType.APPLICATION_OCTET_STREAM);
        return ResponseEntity.ok().contentType(type).cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate()).body(resource);
    }

    @GetMapping("/assets/{id}")
    ResponseEntity<Resource> asset(@PathVariable String id) {
        Resource file = assets.resource(id);
        return ResponseEntity.ok().contentType(assets.media(id)).cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate()).body(file);
    }

    @PostMapping("/portraits/generate")
    Portrait generate(@RequestBody Portrait portrait) throws IOException {
        return openAi.generate(portrait.description(), portrait.referenceId());
    }

    @PostMapping("/transcribe")
    Transcription transcribe(@RequestParam MultipartFile file, @RequestParam(defaultValue = "false") boolean localOnly) throws IOException {
        byte[] data = contents(file);
        String type = AssetService.audioType(data);
        boolean cloud = openAi.enabled() && !localOnly;
        if (!cloud) require(type.equals("wav"), "请先将录音转换为 WAV。");
        String text = cloud ? openAi.transcribe(type, data) : local.transcribe(data);
        if (text.isBlank()) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "没有识别到语音，可以重录或改用文字。");
        return new Transcription(text, cloud ? "openai" : "local");
    }

    @PostMapping("/demo/chat")
    ChatReply demo(@RequestBody ChatRequest request) { return studio.demoReply(request.text()); }

    @PostMapping("/realtime/session")
    ResponseEntity<String> session(@RequestBody RealtimeOffer offer) {
        var settings = studio.realtimeSettings();
        Voice voice = offer.preview() ? studio.validVoice(offer.voice()) : settings.voice();
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/sdp"))
            .cacheControl(CacheControl.noStore()).body(openAi.connect(offer, voice, settings.character()));
    }
}
