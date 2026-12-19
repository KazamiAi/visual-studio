package cn.starport.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

public interface DesignVoiceMapper extends BaseMapper<DesignVoiceRow> {
    @Insert("""
        INSERT INTO character_design_voice (design_id, voice_id)
        VALUES (#{designId}, #{voiceId})
        ON DUPLICATE KEY UPDATE voice_id = #{voiceId}
        """)
    int bind(@Param("designId") long designId, @Param("voiceId") long voiceId);
}
