package cn.starport;

import cn.starport.persistence.DesignSelectionMapper;
import cn.starport.persistence.StudioMapper;
import cn.starport.persistence.StudioRow;
import cn.starport.persistence.VoiceMapper;
import cn.starport.persistence.VoiceRow;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static cn.starport.StudioTypes.*;

@Service
@DependsOnDatabaseInitialization
class StudioService {
    static final CharacterProfile DEFAULT_CHARACTER = new CharacterProfile(
        "星澪", "星港展馆引导员", "欢迎来到星港。想先看看极光舱，还是去旧航线档案室？",
        "这是原创科幻展馆「星港」。极光舱重现行星磁场与太阳风形成的极光。旧航线档案室保存第一艘勘测船「织光号」的航行记录。观星穹顶适合观察双月，夜场开放。星澪是热情克制的展馆引导员，使用自然中文，回答不超过三句，并在资料不足时坦诚说明。"
    );
    static final Voice DEFAULT_VOICE = new Voice("marin", 1.0, "温和、清晰，像在为来访者做导览",
        null, null, null, 0, "auto", .5, .5);
    private static final Set<String> TIMBRES = Set.of("marin", "coral", "cedar", "sage", "mist");
    private static final Set<String> EMOTIONS = Set.of("auto", "neutral", "smile", "surprise");
    private final ObjectMapper json;
    private final StudioMapper studios;
    private final VoiceMapper voices;
    private final AssetService assets;
    private final Live2dModels live2d;
    private final DesignSelectionMapper selections;

    StudioService(ObjectMapper json, StudioMapper studios, VoiceMapper voices, AssetService assets, Live2dModels live2d, DesignSelectionMapper selections) {
        this.json = json;
        this.studios = studios;
        this.voices = voices;
        this.assets = assets;
        this.live2d = live2d;
        this.selections = selections;
    }

    @PostConstruct
    void seed() {
        if (studios.selectById(1L) != null) return;
        StudioRow entry = new StudioRow();
        entry.id = 1L;
        entry.characterJson = encode(DEFAULT_CHARACTER);
        entry.appearanceJson = encode(new Portrait("银白短发、紫色瞳孔、深色制服的科幻展馆引导员", null, null, null, null));
        entry.voiceJson = encode(DEFAULT_VOICE);
        studios.insert(entry);
    }

    StudioView view(String mode, boolean transcription, SpeechCapabilities speech) {
        StudioRow entry = studios.selectById(1L);
        return new StudioView(mode, transcription, read(entry.characterJson, CharacterProfile.class),
            read(entry.appearanceJson, Portrait.class), read(entry.voiceJson, Voice.class), version(entry.publishedVoiceId),
            voices.selectList(new QueryWrapper<VoiceRow>().orderByDesc("id").last("LIMIT 50")).stream()
                .map(this::version).toList(), appliedDesign(), speech);
    }

    CharacterProfile character() {
        return read(studios.selectById(1L).characterJson, CharacterProfile.class);
    }

    RealtimeSettings realtimeSettings() {
        var current = studios.selectById(1L);
        return new RealtimeSettings(read(current.characterJson, CharacterProfile.class),
            version(current.publishedVoiceId).voice());
    }

    @Transactional
    public CharacterProfile saveCharacter(CharacterProfile value) {
        CharacterProfile profile = normalizeCharacter(value, true);
        update("character_json", encode(profile));
        selections.deleteById(1L);
        return profile;
    }

    @Transactional
    public Portrait savePortrait(Portrait value) {
        Portrait portrait = normalizePortrait(value, true);
        update("appearance_json", encode(portrait));
        selections.deleteById(1L);
        return portrait;
    }

    CharacterProfile normalizeCharacter(CharacterProfile value, boolean complete) {
        require(value != null, "缺少角色设定。");
        return new CharacterProfile(
            characterText(value.name(), 32, "角色名", complete),
            characterText(value.title(), 48, "身份", complete),
            characterText(value.greeting(), 180, "开场白", complete),
            characterText(value.lore(), 2400, "角色与展品资料", complete)
        );
    }

    private String characterText(String text, int max, String label, boolean complete) {
        return complete ? requiredText(text, max, label) : optionalText(text, max, label);
    }

    Portrait normalizePortrait(Portrait value, boolean complete) {
        require(value != null, "缺少立绘配置。");
        boolean allowMissing = !complete || value.live2dId() != null;
        assets.verifyImage(value.neutral(), allowMissing);
        assets.verifyImage(value.smile(), allowMissing);
        assets.verifyImage(value.surprise(), allowMissing);
        assets.verifyImage(value.referenceId(), true);
        live2d.verify(value.live2dId());
        return new Portrait(optionalText(value.description(), 600, "形象描述"),
            value.referenceId(), value.neutral(), value.smile(), value.surprise(), value.live2dId());
    }

    AppliedDesign appliedDesign() {
        var selected = selections.selectById(1L);
        return selected == null ? null : new AppliedDesign(selected.designId, selected.revision);
    }

    DesignSnapshot designSnapshot() {
        var current = studios.selectById(1L);
        return new DesignSnapshot(read(current.characterJson, CharacterProfile.class), read(current.appearanceJson, Portrait.class));
    }

    void lockState() {
        studios.selectOne(new QueryWrapper<StudioRow>().eq("id", 1L).last("FOR UPDATE"));
    }

    void applyDesign(CharacterProfile profile, Portrait portrait) {
        studios.update(null, new UpdateWrapper<StudioRow>().eq("id", 1L)
            .set("character_json", encode(profile)).set("appearance_json", encode(portrait)));
    }

    Voice validVoice(Voice value) {
        require(value != null && value.timbre() != null && TIMBRES.contains(value.timbre()), "请选择有效音色。");
        require(Double.isFinite(value.speed()) && value.speed() >= .5 && value.speed() <= 2, "语速应在 0.5 到 2.0 之间。");
        require(value.pitch() >= -12 && value.pitch() <= 12, "音高应在 -12 到 +12 半音之间。");
        require(EMOTIONS.contains(value.emotion()), "请选择有效的情感。");
        require(inUnitRange(value.emotionIntensity()), "情感强度应在 0 到 1 之间。");
        require(inUnitRange(value.stability()), "声音稳定性应在 0 到 1 之间。");
        assets.verifyAudio(value.sampleId(), true);
        Double start = value.clipStart();
        Double end = value.clipEnd();
        if (start != null || end != null) {
            require(value.sampleId() != null && start != null && end != null && Double.isFinite(start)
                && Double.isFinite(end) && start >= 0 && start < end && end <= 3600, "试听范围无效。");
        }
        return new Voice(value.timbre(), value.speed(), optionalText(value.style(), 160, "语气描述"),
            value.sampleId(), start, end, value.pitch(), value.emotion(), value.emotionIntensity(), value.stability());
    }

    private boolean inUnitRange(double value) { return Double.isFinite(value) && value >= 0 && value <= 1; }

    Voice saveDraft(Voice value) {
        Voice voice = validVoice(value);
        update("voice_json", encode(voice));
        return voice;
    }

    @Transactional
    public Version publish(Voice value) {
        Voice voice = validVoice(value);
        VoiceRow revision = new VoiceRow();
        revision.voiceJson = encode(voice);
        revision.createdAt = LocalDateTime.now();
        voices.insert(revision);
        activate(revision.id, revision.voiceJson);
        return version(revision);
    }

    @Transactional
    public Version restore(long id) {
        VoiceRow entry = voices.selectById(id);
        if (entry == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到这条声音版本。");
        activate(id, entry.voiceJson);
        return version(entry);
    }

    private void activate(Long id, String voice) {
        studios.update(null, new UpdateWrapper<StudioRow>().eq("id", 1L)
            .set("voice_json", voice).set("published_voice_id", id));
    }

    ChatReply demoReply(String request) {
        String text = requiredText(request, 800, "提问");
        CharacterProfile profile = character();
        if (text.matches("(?s).*(突然|提前|意外|惊讶|紧急).*")) {
            return new ChatReply("咦，这个变化来得真突然！先在展台等一下，我帮你确认最新的航线安排。", "surprise");
        }
        if (text.matches("(?s).*(极光|磁场).*")) {
            return new ChatReply("极光舱的光幕在重现太阳风遇到行星磁场的过程。走到中央，抬头就能看见光带在你头顶展开。", "smile");
        }
        if (text.matches("(?s).*(档案|航线|织光).*")) {
            return new ChatReply("旧航线档案室保存着织光号的航行记录。你可以从第一份勘测日志开始，那里有星港最早的坐标。", "neutral");
        }
        if (text.matches("(?s).*(双月|观星|穹顶|夜场).*")) {
            return new ChatReply("双月要去观星穹顶看，夜场才开放。届时沿地面的紫色灯带就能找到入口。", "smile");
        }
        if (text.matches("(?s).*(你好|欢迎|是谁|名字|介绍).*")) {
            return new ChatReply(profile.greeting(), "smile");
        }
        return new ChatReply("我是" + profile.name() + "。我可以带你看看极光舱、旧航线档案室或观星穹顶。你想从哪里开始？", "neutral");
    }

    private void update(String column, Object value) {
        studios.update(null, new UpdateWrapper<StudioRow>().eq("id", 1L).set(column, value));
    }

    private Version version(Long id) {
        return id == null ? new Version(null, DEFAULT_VOICE, null) : version(voices.selectById(id));
    }

    private Version version(VoiceRow row) {
        return new Version(row.id, read(row.voiceJson, Voice.class), row.createdAt);
    }

    String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException error) { throw new IllegalStateException("Cannot serialize studio state", error); }
    }

    <T> T read(String value, Class<T> type) {
        try { return json.readValue(value, type); }
        catch (JsonProcessingException error) { throw new IllegalStateException("Cannot read studio state", error); }
    }

    static String requiredText(String text, int max, String field) {
        String value = optionalText(text, max, field);
        require(!value.isBlank(), "请填写" + field + "。");
        return value;
    }

    static String optionalText(String text, int max, String field) {
        String value = text == null ? "" : text.strip();
        require(value.length() <= max, field + "最多 " + max + " 字。");
        return value;
    }

    static void require(boolean valid, String detail) {
        if (!valid) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }
}
