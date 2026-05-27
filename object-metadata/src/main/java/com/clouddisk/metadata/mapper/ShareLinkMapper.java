package com.clouddisk.metadata.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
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

    @Select("SELECT * FROM share_link "
            + "WHERE user_id = #{userId} "
            + "ORDER BY created_at DESC")
    List<ShareLink> findByOwnerUserId(@Param("userId") Long userId);

    @Select("SELECT * FROM share_link "
            + "WHERE user_id = #{userId} "
            + "ORDER BY created_at DESC")
    Page<ShareLink> findByOwnerUserIdPage(@Param("userId") Long userId, Page<ShareLink> page);
}
