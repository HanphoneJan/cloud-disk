package com.clouddisk.metadata.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.clouddisk.metadata.entity.AccessKeyInfo;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AccessKeyMapper extends BaseMapper<AccessKeyInfo> {
}
