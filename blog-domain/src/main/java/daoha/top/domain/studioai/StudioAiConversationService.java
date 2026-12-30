package daoha.top.domain.studioai;

import daoha.top.domain.activity.service.StudioActivityService;
import daoha.top.types.exception.SiteException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.util.List;
import java.util.function.Predicate;

/** 旧版任务与自动对话共享同一个提交入口。只记动作，不留会话编号、附件名或内容。 */
@Service
public class StudioAiConversationService {
    private final StudioAiStore store;
    private final StudioAiAttachments attachments;
    private final StudioActivityService activity;

    public StudioAiConversationService(StudioAiStore store, StudioAiAttachments attachments,
                                       StudioActivityService activity) {
        this.store = store;
        this.attachments = attachments;
        this.activity = activity;
    }

    StudioAgent.State previous(StudioAiStore.Work work, List<StudioAiStore.Message> history) {
        if (history.isEmpty()) return StudioAgent.State.empty();
        var key = history.get(history.size() - 1).requestId();
        var state = store.agentState(work.owner(), work.conversationId(), key);
        return state == null ? StudioAgent.State.empty() : state;
    }

    /** 重试失败的旧消息时，当前的上一条完成记录可能属于更晚的请求。只能确认紧邻的提示。 */
    boolean followsDeletionPrompt(StudioAiStore.Work work, StudioAgent.SeriesRef pending) {
        return followsPrompt(work,state -> pending.equals(state.series()));
    }

    boolean followsPrompt(StudioAiStore.Work work, Predicate<StudioAgent.State> expected) {
        var history=store.recentCompleted(work.owner(),work.conversationId(),2);
        if (history.isEmpty()) return false;
        var prompt=history.get(history.size()-1);
        var state=store.agentState(work.owner(),work.conversationId(),prompt.requestId());
        if (state==null || !expected.test(state)) return false;
        var after=store.history(work.owner(),work.conversationId(),prompt.id(),2);
        return after.size()==1 && "user".equals(after.get(0).role()) && work.requestId().equals(after.get(0).requestId());
    }

    @Transactional
    public void finish(StudioAiStore.Work work, String text, String slug, StudioAgent.State state) {
        // 先按租约将 RUNNING 改为 DONE。重复提交或过期任务无法通过该条件写入。
        store.finish(work.owner(), work.conversationId(), work.requestId(), work.lease(), text, slug, state);
        activity.record(work.owner(), "AI_TURN", null);
    }

    @Transactional
    public void delete(long owner, long id) {
        if (id < 1) throw SiteException.invalid("对话编号无效");
        store.deleteIdleConversation(owner, id);
        activity.record(owner, "AI_DELETE", null);
    }

    @Transactional
    public StudioAiAttachments.Info upload(long owner, String name, InputStream input) {
        var file = attachments.upload(owner, name, input);
        activity.record(owner, "AI_ATTACHMENT", null);
        return file;
    }

    public void removePending(long owner, long id) {
        attachments.removePending(owner, id);
    }

    public StudioAiAttachments.Download open(long owner, long id) {
        return attachments.open(owner, id);
    }
}
