package com.clouddisk.metadata.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.clouddisk.metadata.entity.ShareLink;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface ShareLinkMapper extends BaseMapper<ShareLink> {

    @Update("UPDATE share_link SET current_downloads = current_downloads + 1 "
            + "WHERE id = #{id} AND (max_downloads = 0 OR current_downloads < max_downloads)")
    int incrementDownloadCount(@Param("id") Long id);

    @Select("SELECT sl.* FROM share_link sl "
            + "INNER JOIN bucket_info bi ON sl.bucket_id = bi.id "
            + "WHERE bi.owner_user_id = #{userId} "
            + "ORDER BY sl.created_at DESC")
    List<ShareLink> findByOwnerUserId(@Param("userId") Long userId);
}
