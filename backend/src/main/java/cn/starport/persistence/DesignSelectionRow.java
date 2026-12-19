package cn.starport.persistence;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("studio_design_selection")
public class DesignSelectionRow {
    @TableId
    public Long studioId;
    public Long designId;
    public int revision;
}
