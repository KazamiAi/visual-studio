package cn.starport.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;

public interface DesignSelectionMapper extends BaseMapper<DesignSelectionRow> {
    @Insert("""
        INSERT INTO studio_design_selection (studio_id, design_id, revision)
        VALUES (1, #{designId}, #{revision})
        ON DUPLICATE KEY UPDATE design_id = #{designId}, revision = #{revision}
        """)
    void selectDesign(long designId, int revision);
}
