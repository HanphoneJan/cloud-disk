package com.clouddisk.metadata.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.clouddisk.metadata.entity.ObjectInfo;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ObjectInfoMapper extends BaseMapper<ObjectInfo> {

    @Select("SELECT COUNT(*) FROM object_info WHERE bucket_id = #{bucketId} AND status = 'NORMAL'")
    long countByBucketId(@Param("bucketId") Long bucketId);

    @Select("SELECT COALESCE(SUM(size), 0) FROM object_info WHERE bucket_id = #{bucketId} AND status = 'NORMAL'")
    long sumSizeByBucketId(@Param("bucketId") Long bucketId);
}
