package com.ruoyi.member.exception;

public class ExpiredSessionException extends RuntimeException
{
    public ExpiredSessionException()
    {
        super("请重新登录");
    }
}
