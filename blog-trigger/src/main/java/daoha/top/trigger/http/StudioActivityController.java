package daoha.top.trigger.http;

import daoha.top.api.IStudioActivityService;
import daoha.top.api.dto.StudioActivityDTO;
import daoha.top.api.response.Response;
import daoha.top.domain.activity.service.StudioActivityService;
import daoha.top.types.enums.ResponseCode;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/activity")
public class StudioActivityController implements IStudioActivityService {
    private final AdminSession session;
    private final StudioActivityService activity;

    public StudioActivityController(AdminSession session, StudioActivityService activity) {
        this.session = session;
        this.activity = activity;
    }

    @Override @GetMapping
    public Response<StudioActivityDTO> activity(@RequestParam(name = "year", required = false) Integer year) {
        var calendar = activity.calendar(session.currentId(), year);
        var days = calendar.days().stream().map(day -> new StudioActivityDTO.Day(day.date(), day.count(),
                day.actions().stream().map(a -> new StudioActivityDTO.Action(a.code(), a.label(), a.count())).toList())).toList();
        var dto = new StudioActivityDTO(calendar.startDate(), calendar.endDate(), calendar.today(),
                calendar.firstYear(), calendar.total(), days.size(), days);
        return new Response<>(ResponseCode.SUCCESS.getCode(), ResponseCode.SUCCESS.getInfo(), dto);
    }
}
