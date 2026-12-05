package com.Hotel.Module_CheckInCheckOut.controller;

import com.Hotel.Module_CheckInCheckOut.service.HousekeepingService;
import com.Hotel.Module_CheckInCheckOut.entity.RoomCleaningStatus;
import com.Hotel.Module_CheckInCheckOut.service.HousekeepingService.RoomView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/housekeeping/rooms")
public class HousekeepingController {
    private com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session session(Authentication a){return a.getDetails() instanceof com.Hotel.Module_TaiKhoan.security.JwtTokenProvider.Session s?s:null;}
    private final HousekeepingService housekeeping;

    public HousekeepingController(HousekeepingService housekeeping) {
        this.housekeeping = housekeeping;
    }

    /**
     * {@code expectedStatus} and {@code expectedVersion} are the status and version the caller read from
     * {@code GET /api/v1/housekeeping/rooms} (OC-21.01 trangThaiHienTai).
     */
    public record CleaningRequest(@NotNull RoomCleaningStatus expectedStatus, @NotNull @PositiveOrZero Integer expectedVersion,
                                  @NotNull RoomCleaningStatus cleaningStatus) {}
    public record CleaningResponse(long roomId, RoomCleaningStatus cleaningStatus, int version, boolean changed) {}
    public record AssignmentRequest(@NotNull Long workerId,@NotNull @PositiveOrZero Integer expectedVersion) {}

    @GetMapping("/workers")
    public List<com.Hotel.Module_CheckInCheckOut.repository.JdbcHousekeepingAssignmentRepository.Worker> workers(Authentication authentication) {
        return housekeeping.workers(authentication.getName(),session(authentication));
    }

    @GetMapping("/assignments")
    public List<com.Hotel.Module_CheckInCheckOut.repository.JdbcHousekeepingAssignmentRepository.Assignment> assignments(Authentication authentication) {
        return housekeeping.assignments(authentication.getName(),session(authentication));
    }

    @PostMapping("/{id}/assign")
    public void assign(@PathVariable long id,@Valid @RequestBody AssignmentRequest request,Authentication authentication,jakarta.servlet.http.HttpServletRequest http) {
        housekeeping.assign(id,request.workerId(),request.expectedVersion(),authentication.getName(),session(authentication),http.getRemoteAddr());
    }

    /** Rooms of the caller's branch with their current version; {@code cleaningStatus} filters. */
    @GetMapping
    public List<RoomView> rooms(@RequestParam(required = false) RoomCleaningStatus cleaningStatus,
            @RequestParam(required=false) Integer floor,
            @RequestParam(required=false) com.Hotel.Module_CheckInCheckOut.entity.HousekeepingRoom.Status status, Authentication authentication) {
        return housekeeping.rooms(authentication.getName(),session(authentication),floor,cleaningStatus,status);
    }

    @GetMapping("/{id}")
    public RoomView room(@PathVariable long id, Authentication authentication) {
        return housekeeping.room(id, authentication.getName(),session(authentication));
    }

    @PutMapping("/{id}/cleaning-status")
    public CleaningResponse update(@PathVariable long id, @Valid @RequestBody CleaningRequest request,
                                   Authentication authentication,jakarta.servlet.http.HttpServletRequest http) {
        var result = housekeeping.update(id, request.expectedStatus(), request.expectedVersion(),
                request.cleaningStatus(), authentication.getName(),session(authentication),http.getRemoteAddr());
        return new CleaningResponse(id, result.cleaningStatus(), result.version(), result.changed());
    }
}
