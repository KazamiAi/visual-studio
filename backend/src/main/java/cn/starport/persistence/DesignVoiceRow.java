package cn.starport.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("character_design_voice")
public class DesignVoiceRow {
    @TableId(type = IdType.INPUT)
    public Long designId;
    public Long voiceId;
}
