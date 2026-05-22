package com.clouddisk.metadata.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.clouddisk.metadata.entity.BucketInfo;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface BucketInfoMapper extends BaseMapper<BucketInfo> {

    /**
     * 原子更新 usedBytes，避免 read-modify-write 的丢失更新问题。
     */
    @Update("UPDATE bucket_info SET used_bytes = used_bytes + #{delta} WHERE id = #{id}")
    int updateUsedBytes(@Param("id") Long id, @Param("delta") long delta);
}
