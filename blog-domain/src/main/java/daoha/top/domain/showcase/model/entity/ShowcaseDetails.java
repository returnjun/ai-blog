package daoha.top.domain.showcase.model.entity;

import daoha.top.domain.publication.model.valobj.PublicationContent;

/** 两类可展示内容在编辑和发布时需要的业务能力。 */
public interface ShowcaseDetails<T> extends PublicationContent {
    T normalized();
}
