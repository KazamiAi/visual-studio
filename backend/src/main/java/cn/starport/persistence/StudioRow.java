package cn.starport.persistence;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("studio_state")
public class StudioRow {
    @TableId
    public Long id;
    public String characterJson;
    public String appearanceJson;
    public String voiceJson;
    public Long publishedVoiceId;
}
