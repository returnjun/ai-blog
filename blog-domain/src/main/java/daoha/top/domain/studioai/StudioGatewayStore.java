package daoha.top.domain.studioai;

import java.util.Optional;

public interface StudioGatewayStore {
    Optional<StudioGateway> find(long owner);
    void save(long owner, StudioGateway value);
    void assertCurrent(long owner, long version);
}
