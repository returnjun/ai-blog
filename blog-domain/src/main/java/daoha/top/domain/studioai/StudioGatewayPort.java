package daoha.top.domain.studioai;

/** One immutable connection per turn, shared by routing and all subsequent tool rounds. */
public interface StudioGatewayPort {
    StudioGateway initial();
    StudioAiModel connect(StudioGateway gateway);
    StudioAgent agent(StudioGateway gateway);
    void probe(StudioGateway gateway);
}
