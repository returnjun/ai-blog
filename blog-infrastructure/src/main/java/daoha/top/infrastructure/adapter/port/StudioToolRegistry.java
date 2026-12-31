package daoha.top.infrastructure.adapter.port;

import com.alibaba.fastjson.JSONObject;
import daoha.top.domain.studioai.StudioAgent.*;
import daoha.top.domain.studioai.StudioAiModel.Tools;
import java.util.*;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;
import static daoha.top.infrastructure.adapter.port.StudioAiModelClient.*;

/** 目录只存声明和无状态的处理器。每次请求单独创建工具范围，网关和会话之间不共享授权。 */
final class StudioToolRegistry {
    static final String LOAD = "load_tools";
    static final String ROUTE = "route_request";
    static final String PREPARE = "prepare_article";
    static final String WEB = "search_web";
    static final String ASK = "ask_user";
    static final StudioToolRegistry INSTANCE = new StudioToolRegistry();

    @FunctionalInterface interface Reader { String read(Tools tools, JSONObject args); }
    @FunctionalInterface interface Decoder {
        Decision decode(String name, String target, String evidence, Map<String,Object> fields);
    }
    record Group(BiPredicate<String,State> relevant, String prompt, Decoder decode) {}
    record Command(Group group, Pattern hint, boolean query) {}
    private final Map<String,Map<String,Object>> schemas = new LinkedHashMap<>();
    private final Map<String,Command> commands = new LinkedHashMap<>();
    private final Map<String,List<String>> resources = new LinkedHashMap<>();
    private final Map<String,Reader> readers = new LinkedHashMap<>();
    private final Set<String> proposals = new LinkedHashSet<>();
    private boolean sealed;

    private StudioToolRegistry() {
        StudioReadTools.register(this);
        StudioWritingTools.register(this);
        StudioManagementTools.register(this);
        add(StudioAgentClient.route(resources.keySet()));
        Set<String> writes = new HashSet<>();
        for (var action : Action.values()) writes.addAll(action.operations());
        Set<String> declared = new HashSet<>(schemas.keySet());
        declared.removeAll(commands.keySet());
        declared.removeAll(readers.keySet());
        declared.removeAll(Set.of(ROUTE, ASK, PREPARE));
        if (!declared.equals(writes) || !writes.containsAll(proposals) || !readers.containsKey(WEB))
            throw new IllegalStateException("写作工具与领域操作定义不一致");
        sealed=true;
    }

    private String add(Map<String,Object> schema) {
        if (sealed) throw new IllegalStateException("启动后不能修改工具目录");
        String name=name(schema);
        if (LOAD.equals(name) || schemas.putIfAbsent(name,schema)!=null)
            throw new IllegalArgumentException("重复注册工具 "+name);
        return name;
    }
    void write(Map<String,Object> schema, boolean legacyProposal) {
        String name=add(schema);
        if (legacyProposal) proposals.add(name);
    }
    void read(String group, Map<String,Object> schema, Reader reader) {
        String name=add(schema);
        readers.put(name,reader);
        // 外网访问只能由服务端核对的本轮检索词开启，不加入可发现的本地资料。
        if (!WEB.equals(name)) resources.computeIfAbsent(group,k->new ArrayList<>()).add(name);
    }
    void command(Group group, String hint, Map<String,Object> schema) {
        commands.put(add(schema),new Command(group,Pattern.compile(hint,Pattern.CASE_INSENSITIVE),false));
    }
    void query(Group group, String hint, Map<String,Object> schema) {
        commands.put(add(schema),new Command(group,Pattern.compile(hint,Pattern.CASE_INSENSITIVE),true));
    }

    static String name(Map<String,Object> schema) {
        return (String)((Map<?,?>)schema.get("function")).get("name");
    }
    static boolean offered(List<Map<String,Object>> offered,String operation) {
        return offered.stream().anyMatch(schema->name(schema).equals(operation));
    }
    boolean proposal(String name) { return proposals.contains(name); }
    Set<String> catalog() { return Collections.unmodifiableSet(schemas.keySet()); }
    Set<String> groups() { return Collections.unmodifiableSet(resources.keySet()); }
    Reader reader(String name) { return Objects.requireNonNull(readers.get(name)); }

    /** 关键词只用于首批预取。其余候选仍可被发现，且只在同一业务范围内。 */
    final class Routing {
        private final Set<String> names=new LinkedHashSet<>(List.of(ROUTE));
        private final Set<String> deferred=new LinkedHashSet<>();
        private final Set<Group> active=new LinkedHashSet<>();

        Routing(String text,State state) {
            Set<Group> matched=new HashSet<>();
            commands.forEach((name,command)->{
                if (!command.group.relevant.test(text,state)) return;
                active.add(command.group);
                if (command.hint.matcher(text).find()) {
                    names.add(name);
                    matched.add(command.group);
                } else deferred.add(name);
            });
            // 已知业务对象但没有明确动词时，先提供该对象的只读入口，避免误用文章检索。
            for (String name:deferred) {
                var command=commands.get(name);
                if (command.query && !matched.contains(command.group)) names.add(name);
            }
            deferred.removeAll(names);
        }
        String prompt() {
            var result=new StringBuilder();
            active.forEach(group->result.append(group.prompt));
            if (!deferred.isEmpty()) result.append("若本次所需管理工具未列出，先用 load_tools 选择对应工具。仅列出能力不代表授权。");
            return result.toString();
        }
        List<Map<String,Object>> tools() { return select(names,deferred,"加载一个与本轮相关的管理工具，尚不执行。"); }
        boolean deferred(String name) { return deferred.contains(name); }
        void discover(JSONObject args) {
            String name=choice(args,deferred);
            names.clear();
            names.add(ROUTE);
            names.add(name);
            deferred.clear();
        }
        Decision decode(String name,JSONObject args) {
            if (!names.contains(name) || !commands.containsKey(name)) throw invalidReply();
            var fields=new LinkedHashMap<>(args);
            String target=fields.remove("target") instanceof String text ? text.strip() : "";
            String evidence=fields.remove("evidence") instanceof String text ? text.strip() : "";
            return commands.get(name).group.decode.decode(name,target,evidence,fields);
        }
    }

    /** 生成阶段只能扩展站内只读查询。写入、联网、历史接口的待确认改稿由入口分别授权。 */
    final class Generation {
        private final Set<String> names=new LinkedHashSet<>();
        private final Set<String> deferred=new LinkedHashSet<>(resources.keySet());
        private boolean allowProposals;
        private Generation(boolean web) { if (web) names.add(WEB); }
        private void include(String group) {
            if (deferred.remove(group)) names.addAll(resources.get(group));
        }
        void attachmentPages(boolean hasMore) {
            if (hasMore) include("附件");
            else {
                deferred.remove("附件");
                names.removeAll(resources.get("附件"));
            }
        }
        String discover(JSONObject args) {
            String group=choice(args,deferred);
            if (allowProposals && proposals.contains(group)) {
                deferred.remove(group);
                names.add(group);
                return "已加载待确认改稿工具。只提交建议，不直接保存。";
            }
            include(group);
            return "已加载"+group+"查询工具。仅在需要资料时调用。";
        }
        List<Map<String,Object>> tools() {
            return select(names,deferred,allowProposals ? "加载一种只读查询或待确认改稿工具，不直接保存。"
                    : "按需加载一种站内只读查询。普通对话无需调用。");
        }
    }
    Generation generate(Action action,Collection<String> requested,boolean web) {
        var scope=new Generation(web);
        requested.forEach(scope::include);
        if (action==Action.RESTORE) scope.include("历史版本");
        if (action==Action.INSERT_IMAGE) scope.include("媒体库");
        if (!action.operations().isEmpty()) {
            scope.names.add(ASK);
            scope.names.addAll(action.operations());
        }
        return scope;
    }
    Generation legacy(boolean publish,boolean web) {
        var scope=new Generation(web);
        if (publish) scope.names.add(PREPARE);
        else {
            scope.allowProposals=true;
            scope.deferred.addAll(proposals);
        }
        return scope;
    }
    List<Map<String,Object>> preparedArticle() { return List.of(schemas.get(PREPARE)); }

    private List<Map<String,Object>> select(Set<String> names,Set<String> deferred,String description) {
        var selected=new ArrayList<Map<String,Object>>();
        for (String name:names) selected.add(Objects.requireNonNull(schemas.get(name)));
        if (!deferred.isEmpty()) selected.add(function(LOAD,description,Map.of("resource",
                Map.of("type","string","enum",List.copyOf(deferred))),List.of("resource")));
        return List.copyOf(selected);
    }
    private static String choice(JSONObject args,Set<String> options) {
        if (args.size()!=1 || !(args.get("resource") instanceof String group) || !options.contains(group))
            throw invalidReply();
        return group;
    }
}
