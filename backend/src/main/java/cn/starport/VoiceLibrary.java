package cn.starport;

import cn.starport.persistence.LibraryVoiceMapper;
import cn.starport.persistence.LibraryVoiceRow;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import static cn.starport.StudioService.require;
import static cn.starport.StudioTypes.*;

@Service
class VoiceLibrary {
    private final LibraryVoiceMapper voices;
    private final StudioService studio;

    VoiceLibrary(LibraryVoiceMapper voices, StudioService studio) {
        this.voices = voices;
        this.studio = studio;
    }

    List<LibraryVoice> list() {
        return voices.selectList(new QueryWrapper<LibraryVoiceRow>().orderByDesc("created_at", "id"))
            .stream().map(this::toVoice).toList();
    }

    LibraryVoice get(long id) {
        var row = voices.selectById(id);
        if (row == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到这条库中声线。");
        }
        return toVoice(row);
    }

    LibraryVoice save(LibraryVoiceSave request) {
        require(request != null, "缺少声线内容。");
        var row = new LibraryVoiceRow();
        row.name = StudioService.requiredText(request.name(), 64, "声线名称");
        row.voiceJson = studio.encode(studio.validVoice(request.voice()));
        row.createdAt = LocalDateTime.now();
        try {
            voices.insert(row);
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "声音库已有同名声线，请换一个名称。");
        }
        return toVoice(row);
    }

    Version apply(long id) {
        return studio.publish(get(id).voice());
    }

    private LibraryVoice toVoice(LibraryVoiceRow row) {
        return new LibraryVoice(row.id, row.name, studio.read(row.voiceJson, Voice.class), row.createdAt);
    }
}
