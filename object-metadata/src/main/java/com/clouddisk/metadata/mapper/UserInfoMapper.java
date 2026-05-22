package com.clouddisk.metadata.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.clouddisk.metadata.entity.UserInfo;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserInfoMapper extends BaseMapper<UserInfo> {
}
