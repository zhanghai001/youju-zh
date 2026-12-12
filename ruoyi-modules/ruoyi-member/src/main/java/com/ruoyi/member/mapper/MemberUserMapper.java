package com.ruoyi.member.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ruoyi.member.domain.MemberUser;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface MemberUserMapper extends BaseMapper<MemberUser>
{
    int registerIfAbsent(MemberUser member);

    Long lockActiveId(MemberUser member);

    int recordLogin(MemberUser member);
}
