package daoha.top.domain.studioai;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StudioArticleReferenceTest {
    @Test void anExplicitLookupCanBeVerifiedBeforeAskingForMoreInformation() {
        assertTrue(StudioArticleReference.adviceOnly("不要修改也不要发布，只给我起名建议"));
        assertTrue(StudioArticleReference.adviceOnly("检查文章 #5 的 SEO，只给建议。"));
        assertFalse(StudioArticleReference.adviceOnly("请把标题改为《只给建议》"));
        assertFalse(StudioArticleReference.adviceOnly("请修改文章，给我建议之后发布"));
        assertTrue(StudioArticleReference.explicitLookup("帮我查一下本站文章《春天》，引用原文"));
        assertTrue(StudioArticleReference.explicitLookup("请读取文章 #5"));
        assertFalse(StudioArticleReference.explicitLookup("不要查找文章 #5"));
        assertFalse(StudioArticleReference.explicitLookup("请查看相册 #5"));
        assertFalse(StudioArticleReference.explicitLookup("写一篇关于《春天》的博文"));
    }
    @Test void photoAndAlbumNumbersNeverSelectSameIdArticle() {
        var state=StudioAgent.State.forAlbum(new StudioAgent.AlbumRef(3,1,false,null));
        for (String text:List.of("把照片 #8 设为封面","相册 #8 改名为「春天」","把这个相册里的 #8 改为封面")) {
            assertNull(state.referenceHint(text));
            assertNull(StudioArticleReference.resolve("#8",text,state,false).id());
        }
        assertEquals(8L,state.referenceHint("把文章 #8 的标题改为《相册》"));
        assertFalse(StudioArticleReference.albumSubject("请写一篇关于相册的博客",state));
    }
    @Test void releaseRequiresAnUnambiguousInstructionAndAPinnedArticle() {
        var intent = new StudioAgent.Intent(StudioAgent.Action.VISIBILITY,"LAST","","","PUBLIC",
                false,false,false,"公开发布","","");
        String release="把刚才那篇草稿直接公开发布";
        var state=new StudioAgent.State("",3L,0,List.of(),List.of(),List.of());
        var publish=StudioAgent.Intent.explicitRelease(release,state).orElseThrow();
        assertEquals(StudioAgent.Action.PUBLISH_EXISTING,publish.action());
        assertEquals(release,publish.evidence());
        assertTrue(StudioAgent.Intent.explicitRelease(release,StudioAgent.State.empty()).isEmpty());
        assertTrue(StudioAgent.Intent.explicitRelease(release,
                new StudioAgent.State("未完成",3L,0,List.of(),List.of(),List.of())).isEmpty());
        for (String text:List.of(release+"，发布日期写 2025-12-03","先不要公开发布","公开发布","请问能否"+release,
                "举例「"+release+"」",release+"？","把刚才那篇设为公开"))
            assertTrue(StudioAgent.Intent.explicitRelease(text,state).isEmpty(),text);
        assertEquals(StudioAgent.Action.PUBLISH_EXISTING,intent.forTarget(release,3L,3L));
        assertEquals(StudioAgent.Action.VISIBILITY,intent.forTarget(release,3L,4L));
        for (String text : List.of("改成公开","设置为公开，先不发布","先不要公开发布","公开发布？","标题改为《公开发布》"))
            assertEquals(StudioAgent.Action.VISIBILITY,intent.forTarget(text,3L,3L));
    }

    @Test void referToTheSavedArticleEvenWhenTheModelEchoesItsTitle() {
        var recent = new StudioAgent.State("",37L,2,List.of(),List.of(),List.of());
        for (String returned : List.of("LAST","37","#37","慢信","冬日来信")) {
            var ref=StudioArticleReference.resolve(returned,"把刚才发布的文章标题改成《冬日来信》，其他不动",recent,false);
            assertEquals(37L,ref.id());
        }
        var named=StudioArticleReference.resolve("《其他原稿》","把《其他原稿》改成刚才那篇的风格",recent,false);
        assertNull(named.id());
        assertEquals("其他原稿",named.title());
        assertNull(StudioArticleReference.resolve("LAST","把《其他原稿》改成刚才那篇的风格",recent,false).id());
        assertNull(StudioArticleReference.resolve("#200","用200字总结",recent,false).id());
        assertNull(recent.referenceHint("把北京的雪这篇文章的摘要改为冬季"));
        assertNull(StudioArticleReference.resolve("LAST","把北京的雪这篇文章的摘要改为冬季",recent,false).id());
        assertEquals(37L,recent.referenceHint("把刚才那篇标题改为《编号 28》"));
    }

    @Test void bindTheUsersChoiceToOneOfTheActualCandidates() {
        var pending = new StudioAgent.State("改标题",null,null,List.of(39L,28L),List.of(),List.of());
        for (String answer:List.of("28","选 #28，按刚才的要求改。","第二篇","第2个")) {
            assertEquals(28L,StudioArticleReference.choice(answer,pending.choices()));
            assertEquals(28L,StudioArticleReference.resolve("重复标题",answer,pending,true).id());
        }
        assertNull(StudioArticleReference.choice("第3篇",pending.choices()));
        assertNull(StudioArticleReference.resolve("#100","选 #100",pending,true).id());
        assertNull(StudioArticleReference.choice("选 #28 或 #39",pending.choices()));
        assertNull(StudioArticleReference.resolve("LAST","照原来做",pending,true).id());
    }

    @Test void onlyApplyLiteralUserValuesForOneFieldOfAnEdit() {
        var edit = new StudioAgent.Intent(StudioAgent.Action.EDIT,"LAST","","","",false,false,false,
                "修改标题","title","冬日来信");
        assertTrue(edit.literalEdit("标题改成《夏日》").isEmpty());
        var op=edit.literalEdit("修改标题为《冬日来信》").orElseThrow();
        assertEquals("update_article_metadata",op.operation());
        assertEquals(java.util.Map.of("title","冬日来信"),op.fields());
        var negative = new StudioAgent.Intent(StudioAgent.Action.REPLY,"","","","",false,false,false,
                "只给建议","title","冬日来信");
        assertTrue(negative.literalEdit("冬日来信，只给建议").isEmpty());
    }

    @Test void aTitleAndAReplacementCannotSilentlyRetargetAnotherArticle() {
        var recent=new StudioAgent.State("",37L,2,List.of(),List.of(),List.of());
        var named=StudioArticleReference.resolve("北京的雪","把北京的雪这篇文章的摘要改成冬季",recent,false);
        assertNull(named.id());
        assertEquals("北京的雪",named.title());
        for (String replacement:List.of("《编号 28》","“#28”","编号 28","#28")) {
            String request="把刚才那篇标题改为"+replacement;
            assertEquals(37L,StudioArticleReference.resolve("LAST",request,recent,false).id());
        }
        assertEquals(28L,StudioArticleReference.resolve("#28","把 #28 标题改为《#37》",recent,false).id());
        assertNull(StudioArticleReference.resolve("LAST","给这篇文章插入图片 #28",recent,false).id());
        assertEquals(37L,StudioArticleReference.resolve("刚才那篇","把刚才那篇发布",recent,false).id());
        assertEquals(37L,StudioArticleReference.resolve("LAST","把标题改成《冬日来信》",recent,false).id());
        assertNull(StudioArticleReference.resolve("LAST","把 #28 和 #37 同时公开发布",recent,false).id());
        assertEquals("",StudioArticleReference.resolve("夏日","把标题改成《夏日》",StudioAgent.State.empty(),false).title());
    }

    @Test void ambiguousSelectionsAreNotSingleArticleCommands() {
        var pending=new StudioAgent.State("改摘要",null,null,List.of(39L,28L),List.of(),List.of());
        for (String ambiguous:List.of("第一篇还是第二篇","第一篇和第二篇都改","选第二篇和 #39","选 #100","选 #39 或 #28")) {
            assertNull(StudioArticleReference.choice(ambiguous,pending.choices()));
            assertNull(StudioArticleReference.resolve("#39",ambiguous,pending,true).id());
        }
        assertFalse(StudioArticleReference.selection("把《第二篇》摘要改为“#39”",pending.choices()));
        assertEquals(28L,StudioArticleReference.choice("就选第二篇",pending.choices()));
    }

    @Test void onlyTheCurrentReadOrTheSamePendingTaskMayCarryArticleContext() {
        var pinned=StudioAgent.State.afterReply(java.util.Optional.of(new StudioAiModel.ArticleRead(42,3)));
        assertEquals(42L,StudioArticleReference.resolve("LAST","改这篇的摘要",pinned,false).id());
        assertTrue(pinned.stale(42L,4));
        assertFalse(pinned.stale(42L,3));
        assertNull(StudioAgent.State.afterReply(java.util.Optional.empty()).articleId());
        var other=pinned.asking("帮我改一下《另一篇》",false,false,List.of());
        assertNull(other.articleId());
        assertNull(StudioArticleReference.resolve("LAST","改成五月",other,true).id());
        assertEquals("另一篇",StudioArticleReference.resolve("另一篇","改成五月",other,true).title());
        var same=pinned.asking("帮我改一下这篇",false,true,List.of());
        assertEquals(42L,StudioArticleReference.resolve("LAST","改成五月",same,true).id());
    }
}
