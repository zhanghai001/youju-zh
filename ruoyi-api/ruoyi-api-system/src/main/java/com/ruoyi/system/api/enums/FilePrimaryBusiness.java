package com.ruoyi.system.api.enums;

/** First-level file businesses must be registered here. */
public enum FilePrimaryBusiness
{
    COMMON("COMMON", "Common"),
    USER("user", "User"),
    IMPORT("Import", "Import");

    private final String code;
    private final String description;

    FilePrimaryBusiness(String code, String description)
    {
        this.code = code;
        this.description = description;
    }

    public String getCode() { return code; }
    public String getDescription() { return description; }

    public static FilePrimaryBusiness fromCode(String code)
    {
        if (code == null || code.isEmpty()) return COMMON;
        for (FilePrimaryBusiness value : values())
            if (value.code.equalsIgnoreCase(code)) return value;
        throw new IllegalArgumentException("unsupported primary file business: " + code);
    }

    public static boolean contains(String code)
    {
        if (code == null) return false;
        for (FilePrimaryBusiness value : values())
        {
            if (value.code.equalsIgnoreCase(code)) return true;
        }
        return false;
    }
}
