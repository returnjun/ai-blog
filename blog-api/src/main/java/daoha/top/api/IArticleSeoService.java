package daoha.top.api;

import daoha.top.api.response.Response;

public interface IArticleSeoService {
    record Settings(String title, String description, String coverAlt, Boolean noIndex, Long version) {}
    record Redirect(String slug) {}
    Response<Settings> get(long id);
    Response<Settings> save(long id, Settings input);
    Response<Redirect> redirect(String slug);
}
