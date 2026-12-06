package com.ruoyi.system.api.enums;

/** Second-level file businesses must be bound to a first-level business. */
public enum FileSecondaryBusiness
{
    GENERAL("GENERAL", "General attachment", FilePrimaryBusiness.COMMON),
    USER_IMAGES("images", "User avatar", FilePrimaryBusiness.USER, true),
    IMPORT_EXCEL("excel", "Excel import image", FilePrimaryBusiness.IMPORT, true);

    private final String code;
    private final String description;
    private final FilePrimaryBusiness primaryBusiness;
    private final boolean anonymousRead;

    FileSecondaryBusiness(String code, String description, FilePrimaryBusiness primaryBusiness)
    {
        this(code, description, primaryBusiness, false);
    }

    FileSecondaryBusiness(String code, String description, FilePrimaryBusiness primaryBusiness, boolean anonymousRead)
    {
        this.code = code;
        this.description = description;
        this.primaryBusiness = primaryBusiness;
        this.anonymousRead = anonymousRead;
    }

    public String getCode() { return code; }
    public String getDescription() { return description; }
    public FilePrimaryBusiness getPrimaryBusiness() { return primaryBusiness; }

    public static FileSecondaryBusiness fromCode(String code)
    {
        if (code == null || code.isEmpty()) return GENERAL;
        for (FileSecondaryBusiness value : values())
            if (value.code.equalsIgnoreCase(code)) return value;
        throw new IllegalArgumentException("unsupported secondary file business: " + code);
    }

    public static boolean allowsAnonymousRead(String primaryCode, String secondaryCode)
    {
        for (FileSecondaryBusiness value : values())
        {
            if (value.anonymousRead && value.code.equalsIgnoreCase(secondaryCode)
                    && value.primaryBusiness.getCode().equalsIgnoreCase(primaryCode)) return true;
        }
        return false;
    }

    public static boolean matches(String primaryCode, String secondaryCode)
    {
        if (primaryCode == null || secondaryCode == null) return false;
        for (FileSecondaryBusiness value : values())
        {
            if (value.code.equalsIgnoreCase(secondaryCode)
                    && value.primaryBusiness.getCode().equalsIgnoreCase(primaryCode)) return true;
        }
        return false;
    }
}
