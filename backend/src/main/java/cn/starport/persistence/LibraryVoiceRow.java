package cn.starport.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("voice_library")
public class LibraryVoiceRow {
    @TableId(type = IdType.AUTO)
    public Long id;
    public String name;
    public String voiceJson;
    public LocalDateTime createdAt;
}
