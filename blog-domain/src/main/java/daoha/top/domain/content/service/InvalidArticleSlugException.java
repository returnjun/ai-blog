package daoha.top.domain.content.service;

/** 文章地址标识不符合内容域的命名规则。 */
public class InvalidArticleSlugException extends IllegalArgumentException {

    public InvalidArticleSlugException() {
        super("文章标识限 1 至 160 个字符，由小写英文字母、数字和分隔词段的单个短横线组成");
    }
}
