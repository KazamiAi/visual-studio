package cn.starport.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

@TableName("character_design")
public class CharacterDesignRow {
    @TableId(type = IdType.AUTO)
    public Long id;
    public String characterJson;
    public String portraitJson;
    public boolean completed;
    public boolean starterPortrait;
    public int revision;
    public LocalDateTime updatedAt;
}
