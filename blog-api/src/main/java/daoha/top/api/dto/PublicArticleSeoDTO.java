package daoha.top.api.dto;

/** 公开展示只包含自定义内容和索引偏好，版本仅用于站主编辑。 */
public record PublicArticleSeoDTO(String title, String description, String coverAlt, boolean noIndex) {}
