package cn.starport;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import static cn.starport.StudioTypes.*;

@RestController
@RequestMapping("/api/library")
class LibraryController {
    private final CharacterLibrary library;
    private final VoiceLibrary voices;

    LibraryController(CharacterLibrary library, VoiceLibrary voices) {
        this.library = library;
        this.voices = voices;
    }

    @GetMapping("/voices")
    List<LibraryVoice> listVoices() { return voices.list(); }

    @GetMapping("/voices/{id}")
    LibraryVoice voice(@PathVariable long id) { return voices.get(id); }

    @PostMapping("/voices")
    @ResponseStatus(HttpStatus.CREATED)
    LibraryVoice saveVoice(@RequestBody LibraryVoiceSave request) { return voices.save(request); }

    @PostMapping("/voices/{id}/apply")
    Version applyVoice(@PathVariable long id) { return voices.apply(id); }

    @GetMapping
    LibraryView list() { return library.list(); }

    @GetMapping("/{id}")
    CharacterDesign design(@PathVariable long id) { return library.get(id); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CharacterDesign create(@RequestBody DesignSave value) { return library.create(value); }

    @PutMapping("/{id}")
    CharacterDesign update(@PathVariable long id, @RequestBody DesignSave value) { return library.update(id, value); }

    @PostMapping("/{id}/apply")
    AppliedDesign apply(@PathVariable long id, @RequestBody ApplyDesign value) { return library.apply(id, value.revision()); }
}
