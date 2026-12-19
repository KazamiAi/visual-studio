package cn.starport;

import cn.starport.persistence.CharacterDesignMapper;
import cn.starport.persistence.CharacterDesignRow;
import cn.starport.persistence.DesignSelectionMapper;
import cn.starport.persistence.DesignVoiceMapper;
import cn.starport.persistence.DesignVoiceRow;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import java.time.LocalDateTime;
import java.util.stream.Collectors;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static cn.starport.StudioService.require;
import static cn.starport.StudioTypes.*;

@Service
class CharacterLibrary implements ApplicationRunner {
    private final CharacterDesignMapper designs;
    private final DesignSelectionMapper selection;
    private final StudioService studio;
    private final DesignVoiceMapper bindings;
    private final VoiceLibrary voices;

    CharacterLibrary(CharacterDesignMapper designs, DesignSelectionMapper selection, StudioService studio,
                     DesignVoiceMapper bindings, VoiceLibrary voices) {
        this.designs = designs;
        this.selection = selection;
        this.studio = studio;
        this.bindings = bindings;
        this.voices = voices;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        studio.lockState();
        if (designs.selectCount(null) != 0L) return;
        var current = studio.designSnapshot();
        var entry = new CharacterDesignRow();
        entry.characterJson = studio.encode(current.character());
        entry.portraitJson = studio.encode(current.portrait());
        entry.completed = true;
        entry.starterPortrait = current.portrait().neutral() == null;
        entry.revision = 1;
        entry.updatedAt = LocalDateTime.now();
        designs.insert(entry);
        selection.selectDesign(entry.id, entry.revision);
    }

    @Transactional(readOnly = true)
    public LibraryView list() {
        var voiceIds = bindings.selectList(null).stream()
            .collect(Collectors.toMap(row -> row.designId, row -> row.voiceId));
        var items = designs.selectList(new QueryWrapper<CharacterDesignRow>().orderByDesc("updated_at", "id"))
            .stream().map(row -> toDesign(row, voiceIds.get(row.id))).toList();
        return new LibraryView(items, studio.appliedDesign(), voices.list());
    }

    @Transactional(readOnly = true)
    public CharacterDesign get(long id) {
        return toDesign(requireDesign(designs.selectById(id)), voiceId(id));
    }

    @Transactional
    public CharacterDesign create(DesignSave value) {
        var entry = new CharacterDesignRow();
        entry.revision = 1;
        assign(entry, value);
        designs.insert(entry);
        bindVoice(entry.id, value.voiceId());
        return toDesign(entry, value.voiceId());
    }

    @Transactional
    public CharacterDesign update(long id, DesignSave value) {
        require(value != null && value.revision() > 0, "缺少角色设计版本。");
        var entry = requireDesign(designs.selectById(id));
        if (entry.revision != value.revision()) throw conflict();
        assign(entry, value);
        entry.revision++;
        int updated = designs.update(null, new UpdateWrapper<CharacterDesignRow>().eq("id", id)
            .eq("revision", value.revision())
            .set("character_json", entry.characterJson)
            .set("portrait_json", entry.portraitJson)
            .set("completed", entry.completed)
            .set("starter_portrait", entry.starterPortrait)
            .set("revision", entry.revision)
            .set("updated_at", entry.updatedAt));
        if (updated != 1) throw conflict();
        bindVoice(id, value.voiceId());
        return toDesign(entry, value.voiceId());
    }

    @Transactional
    public AppliedDesign apply(long id, int revision) {
        var entry = requireDesign(designs.selectOne(new QueryWrapper<CharacterDesignRow>().eq("id", id).last("FOR UPDATE")));
        if (entry.revision != revision) throw conflict();
        if (!entry.completed) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "请先在形象设计中完成这个角色。");
        }
        CharacterDesign design = toDesign(entry, voiceId(id));
        studio.applyDesign(design.character(), design.portrait());
        if (design.voiceId() != null) voices.apply(design.voiceId());
        selection.selectDesign(id, entry.revision);
        return new AppliedDesign(id, entry.revision);
    }

    private void assign(CharacterDesignRow entry, DesignSave value) {
        require(value != null, "缺少角色设计内容。");
        boolean useStarter = entry.starterPortrait && value.starterPortrait();
        var profile = studio.normalizeCharacter(value.character(), value.completed());
        var portrait = studio.normalizePortrait(value.portrait(), value.completed() && !useStarter);
        if (portrait.neutral() != null) useStarter = false;
        entry.characterJson = studio.encode(profile);
        entry.portraitJson = studio.encode(portrait);
        entry.completed = value.completed();
        entry.starterPortrait = useStarter;
        entry.updatedAt = LocalDateTime.now();
    }

    private CharacterDesign toDesign(CharacterDesignRow entry, Long voiceId) {
        return new CharacterDesign(entry.id, studio.read(entry.characterJson, CharacterProfile.class),
            studio.read(entry.portraitJson, Portrait.class), entry.completed, entry.starterPortrait,
            entry.revision, entry.updatedAt, voiceId);
    }

    private Long voiceId(long designId) {
        DesignVoiceRow binding = bindings.selectById(designId);
        return binding == null ? null : binding.voiceId;
    }

    private void bindVoice(long designId, Long voiceId) {
        if (voiceId == null) {
            bindings.deleteById(designId);
        } else {
            voices.get(voiceId);
            bindings.bind(designId, voiceId);
        }
    }

    private CharacterDesignRow requireDesign(CharacterDesignRow entry) {
        if (entry == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到这个角色设计。");
        return entry;
    }

    private ResponseStatusException conflict() {
        return new ResponseStatusException(HttpStatus.CONFLICT, "角色设计已有新版本，请重新打开后再修改。");
    }
}
