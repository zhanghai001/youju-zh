package com.ruoyi.member;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class RuoYiMemberApplication
{
    public static void main(String[] args)
    {
        SpringApplication.run(RuoYiMemberApplication.class, args);
        System.out.println("=======================微信小程序模块启动成功=======================");
    }
}
