package cn.starport;

import java.time.LocalDateTime;
import java.util.List;

final class StudioTypes {
    private StudioTypes() {}

    record CharacterProfile(String name, String title, String greeting, String lore) {}
    record Portrait(String description, String referenceId, String neutral, String smile, String surprise, String live2dId) {
        Portrait(String description, String referenceId, String neutral, String smile, String surprise) {
            this(description, referenceId, neutral, smile, surprise, null);
        }
    }
    record Voice(String timbre, double speed, String style, String sampleId, Double clipStart, Double clipEnd,
                 Integer pitch, String emotion, Double emotionIntensity, Double stability) {
        Voice {
            if (pitch == null) pitch = 0;
            if (emotion == null) emotion = "auto";
            if (emotionIntensity == null) emotionIntensity = .5;
            if (stability == null) stability = .5;
        }
    }
    record SpeechCapabilities(String engine, boolean stability) {}
    record SpeechRequest(String text, Voice voice, String expression) {}
    record Version(Long id, Voice voice, LocalDateTime createdAt) {}
    record StudioView(String mode, boolean transcription, CharacterProfile character, Portrait portrait,
                      Voice voiceDraft, Version publishedVoice, List<Version> versions, AppliedDesign appliedDesign,
                      SpeechCapabilities speech) {}
    record AppliedDesign(long id, int revision) {}
    record DesignSnapshot(CharacterProfile character, Portrait portrait) {}
    record DesignSave(CharacterProfile character, Portrait portrait, boolean completed, boolean starterPortrait,
                      int revision, Long voiceId) {}
    record CharacterDesign(long id, CharacterProfile character, Portrait portrait, boolean completed,
                           boolean starterPortrait, int revision, LocalDateTime updatedAt, Long voiceId) {}
    record LibraryView(List<CharacterDesign> designs, AppliedDesign appliedDesign, List<LibraryVoice> voices) {}
    record LibraryVoice(long id, String name, Voice voice, LocalDateTime createdAt) {}
    record LibraryVoiceSave(String name, Voice voice) {}
    record ApplyDesign(int revision) {}
    record RealtimeOffer(String sdp, boolean preview, Voice voice) {}
    record RealtimeSettings(CharacterProfile character, Voice voice) {}
    record Transcription(String text, String mode) {}
    record ChatRequest(String text) {}
    record ChatReply(String text, String expression) {}
    record Asset(String id, String url) {}
}
