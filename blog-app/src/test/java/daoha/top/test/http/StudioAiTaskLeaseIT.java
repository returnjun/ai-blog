package daoha.top.test.http;

import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.studioai.StudioAiStore;
import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.types.exception.SiteException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** One uncommitted MySQL transaction keeps this queue entry invisible to unrelated scheduled workers. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudioAiTaskLeaseIT {
    @Autowired StudioAiStore store;
    @Autowired ArticleManagementService articles;
    @Autowired TransactionTemplate transactions;
    @Autowired JdbcTemplate jdbc;
    @Autowired IAdminUserDao admins;
    @Autowired TestRestTemplate http;

    @Test void onlyExplicitRetryCanReplaceAnExpiredLeaseAndPublishOnce() {
        try (var author=AdminHttpFixture.create(admins,http)) {
            long owner=author.id();
            String key=UUID.randomUUID().toString();
            String slug="async-lease-"+key;
            transactions.executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                long id=store.create(owner).id();
                var candidate=new StudioAiStore.Candidate(owner,id,key);
                var accepted=store.enqueue(owner,id,key,"写一篇文章",List.of(),List.of(),"PUBLISH","LIFE",null,"gpt-4o");
                assertEquals("NEW",accepted.state());
                assertEquals("QUEUED",store.task(owner,id,key).state());

                var first=store.claim(candidate);
                assertNotNull(first);
                assertNull(store.claim(candidate));
                assertEquals(1,store.task(owner,id,key).attempt());
                assertEquals(1,jdbc.update("UPDATE studio_ai_turn SET expires_at=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND "
                        +"WHERE conversation_id=? AND lease=?",id,first.lease()));
                assertEquals("FAILED",store.task(owner,id,key).state());
                assertRejected(() -> publish(first,slug));
                assertNull(store.claim(candidate)); // Recovery records failure, without starting another generation.
                assertNull(store.claim(candidate));
                assertEquals("FAILED",store.enqueue(owner,id,key,"写一篇文章",List.of(),List.of(),"PUBLISH","LIFE",null,"gpt-4o").state());
                assertFalse(store.candidates(1000).contains(candidate));
                assertEquals(0,articleCount(owner,slug));

                var retry=store.retry(owner,id,key,1,null);
                assertEquals("QUEUED",retry.state());
                assertEquals(2,retry.attempt());
                assertEquals(2,store.retry(owner,id,key,1,null).attempt());
                var next=store.claim(candidate);
                assertNotNull(next);
                assertNotEquals(first.lease(),next.lease());
                assertNull(store.claim(candidate));
                assertRejected(() -> publish(first,slug));
                store.fail(owner,id,key,first.lease(),"过时工作线程的失败报告");
                assertEquals("RUNNING",store.task(owner,id,key).state());
                assertEquals(0,articleCount(owner,slug));

                publish(next,slug);
                assertRejected(() -> publish(next,slug));
                var done=store.task(owner,id,key);
                assertEquals("DONE",done.state());
                assertEquals(slug,done.articleSlug());
                assertEquals(2,done.attempt());
                assertEquals(1,articleCount(owner,slug));
                assertEquals(List.of("user","assistant"),store.history(owner,id).stream().map(StudioAiStore.Message::role).toList());
            });
        }
    }

    private void publish(StudioAiStore.Work work,String slug) {
        // Same transaction and fence ordering used by StudioAiService before it writes an article.
        store.finish(work.owner(),work.conversationId(),work.requestId(),work.lease(),"已发布",slug);
        var draft=articles.create(work.owner(),new ArticleContent(slug,work.articleType(),"处理权测试","摘要",
                "正文",null,null,List.of(),"PUBLIC",null,null));
        articles.transition(work.owner(),draft.id(),draft.version(),PublicationAction.PUBLISH);
    }

    private int articleCount(long owner,String slug) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM article WHERE owner_id=? AND slug=? AND status='PUBLISHED'",Integer.class,owner,slug);
    }
    private void assertRejected(Runnable operation) {
        assertEquals(SiteException.Kind.CONFLICT,assertThrows(SiteException.class,operation::run).kind());
    }
}
