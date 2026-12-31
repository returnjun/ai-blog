package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.studioai.StudioAgent.ShowcaseIntent;
import java.util.*;
import static daoha.top.infrastructure.adapter.port.StudioAiModelClient.function;

/** 作品与站点工具目录按本轮对象分别激活；不向生成或外部资料阅读阶段开放写入。 */
final class StudioShowcaseTools {
    private static final Map<String,Object> TEXT=Map.of("type","string");
    private static final Map<String,Object> NUMBER=Map.of("type","integer","minimum",0);
    static void register(StudioToolRegistry registry,boolean project) {
        String noun=project?"作品":"工具口袋条目";
        String kind=project?"project":"catalog_tool";
        var group=new StudioToolRegistry.Group((text,state)->ShowcaseIntent.relevant(project,text,state),"""
                管理%s时优先选择对应管理工具，不走文章操作。工具口袋只指站内工具目录，不含 AI 自身可调用的工具。
                target 原样填站主本轮的 #编号 或原名称/网址标识。代词或承接上文且 state.showcase 对象一致用 LAST。
                仅在本轮明确要求写入时摘录本轮整句到 evidence，所有变更由服务端预览和确认，一次只处理一条。
                只传本轮明确要求的字段，不补写默认值。发布时间与发布动作独立，日期和时刻必须明确，原样摘录时间（如昨天15:20、2024-12-28 12:34:56），不推测日期或时区。清空可选值用 clear 字段名数组。
                分析、建议、询问能力选择 route_request REPLY；需读取站内内容选择 resources 中的“%s”。没有明确参数时 ASK。
                """.formatted(noun,project?"作品":"工具目录"),ShowcaseIntent::new);
        registry.query(group,"列出|哪些|多少|清单|全部|所有|列表|浏览|第.+页",
                function("list_"+kind+"s","列出我的"+noun+"，每页20项。",Map.of("page",NUMBER),List.of()));
        registry.query(group,"查看|读取|查询|看看|详情|信息|是什么",
                function("view_"+kind,"按编号、原名或网址标识查看"+noun+"的所有字段。",Map.of("target",TEXT),List.of("target")));
        var fields=new LinkedHashMap<String,Object>();
        fields.put("evidence",TEXT);
        fields.put("name",TEXT);
        fields.put("slug",Map.of("type","string","description","用户明确指定的网址标识"));
        fields.put("sortOrder",NUMBER);
        fields.put("publicationTime",Map.of("type","string","description","用户原话中的完整日期和时间，默认北京时间，不能晚于当前时间"));
        if (project) {
            fields.put("summary",TEXT);
            fields.put("bodyMarkdown",TEXT);
            fields.put("coverMediaId",NUMBER);
            fields.put("techStack",Map.of("type","array","items",TEXT));
            fields.put("repositoryUrl",TEXT);
            fields.put("demoUrl",TEXT);
            fields.put("developmentStage",Map.of("type","string","enum",List.of("DEVELOPING","COMPLETED","MAINTAINING","ARCHIVED")));
            fields.put("featuredRank",NUMBER);
        } else {
            fields.put("description",TEXT);
            fields.put("iconMediaId",NUMBER);
            fields.put("entryUrl",TEXT);
            fields.put("visibility",Map.of("type","string","enum",List.of("PUBLIC","PRIVATE")));
        }
        registry.command(group,"新建|新增|创建|添加|加一个",
                function("create_"+kind,"新建"+noun+"草稿。",Map.copyOf(fields),List.of("name","slug","evidence")));
        fields.put("target",TEXT);
        fields.put("clear",Map.of("type","array","items",Map.of("type","string","enum",project?
                List.of("summary","bodyMarkdown","coverMediaId","techStack","repositoryUrl","demoUrl","featuredRank","publicationTime"):
                List.of("description","iconMediaId","entryUrl","publicationTime"))));
        registry.command(group,"改|换|编辑|设置|设为|调整|更新|更名|清空|清除|取消|排序|移除|去掉|公开|私密|发布时间",
                function("update_"+kind,"局部修改"+noun+"，原样保留未提及字段；清空发布时间限草稿。",fields,List.of("target","evidence")));
        registry.command(group,"发布(?!时间|日期)|上架|下架|上线|下线|删除|删掉|回收站|恢复|还原",
                function("change_"+kind+"_status","变更"+noun+"的发布状态或回收、恢复。不会永久删除。",
                    Map.of("target",TEXT,"evidence",TEXT,"action",Map.of("type","string","enum",List.of("PUBLISH","OFFLINE","TRASH","RESTORE"))),
                    List.of("target","evidence","action")));
    }
}
