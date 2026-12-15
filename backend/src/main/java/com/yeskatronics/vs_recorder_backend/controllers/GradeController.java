package com.yeskatronics.vs_recorder_backend.controllers;

import com.yeskatronics.vs_recorder_backend.dto.ErrorResponse;
import com.yeskatronics.vs_recorder_backend.dto.GradeDTO;
import com.yeskatronics.vs_recorder_backend.security.CustomUserDetailsService;
import com.yeskatronics.vs_recorder_backend.services.GradeService;
import com.yeskatronics.vs_recorder_backend.services.GradeService.Target;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * Replay grading: the matchup engine scores the user's decisions in a replay, or in a
 * Bo3 set's replays, turn by turn.
 *
 * Base path: /api/teams/{teamId}/simulation/grades
 */
@RestController
@RequestMapping("/api/teams/{teamId}/simulation/grades")
@RequiredArgsConstructor
@Tag(name = "Simulation", description = "Matchup engine simulations of a team")
public class GradeController {

    private final GradeService gradeService;
    private final CustomUserDetailsService userDetailsService;

    @GetMapping
    @Operation(
            summary = "Get the team's replay grades in brief",
            description = "Each graded replay's and match's latest job and grade summary, and whether the caller can grade more",
            security = @SecurityRequirement(name = "bearerAuth")
    )
    public ResponseEntity<GradeDTO.StatusResponse> getStatus(@PathVariable Long teamId, Authentication authentication) {
        Long userId = userDetailsService.getUserIdByUsername(authentication.getName());
        return ResponseEntity.ok(gradeService.getStatus(teamId, userId, authentication.getName()));
    }

    @GetMapping("/replays/{replayId}")
    @Operation(summary = "Get a replay's grade in full", security = @SecurityRequirement(name = "bearerAuth"))
    public ResponseEntity<GradeDTO.GradeView> getReplayGrade(@PathVariable Long teamId, @PathVariable Long replayId,
                                                             Authentication authentication) {
        Long userId = userDetailsService.getUserIdByUsername(authentication.getName());
        return ResponseEntity.ok(gradeService.getGrade(teamId, userId, Target.replay(replayId)));
    }

    @GetMapping("/matches/{matchId}")
    @Operation(summary = "Get a Bo3 set's grade in full", security = @SecurityRequirement(name = "bearerAuth"))
    public ResponseEntity<GradeDTO.GradeView> getMatchGrade(@PathVariable Long teamId, @PathVariable Long matchId,
                                                            Authentication authentication) {
        Long userId = userDetailsService.getUserIdByUsername(authentication.getName());
        return ResponseEntity.ok(gradeService.getGrade(teamId, userId, Target.match(matchId)));
    }

    @PostMapping
    @Operation(
            summary = "Grade a replay or a Bo3 set",
            description = "Queues one job and starts the engine. Only replays with open team sheets can be graded. Owner only.",
            security = @SecurityRequirement(name = "bearerAuth")
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "202", description = "Queued"),
            @ApiResponse(responseCode = "400", description = "No open team sheets, an unsupported regulation, no team paste, or not the team's replay",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "403", description = "Not allowed, or simulations are off",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Already being graded, or nothing changed since the last grade (resubmit with force)",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "429", description = "Daily limit reached",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<GradeDTO.GradeView> submit(@PathVariable Long teamId,
                                                     @Valid @RequestBody GradeDTO.SubmitRequest request,
                                                     Authentication authentication) {
        Long userId = userDetailsService.getUserIdByUsername(authentication.getName());
        Target target = new Target(request.getReplayId(), request.getMatchId());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(gradeService.submit(
                teamId, userId, authentication.getName(), target, request.getPlayer(), request.isForce()));
    }

    @DeleteMapping("/replays/{replayId}")
    @Operation(summary = "Cancel a replay's unfinished grade", description = "Owner only.",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ResponseEntity<GradeDTO.GradeView> cancelReplay(@PathVariable Long teamId, @PathVariable Long replayId,
                                                           Authentication authentication) {
        Long userId = userDetailsService.getUserIdByUsername(authentication.getName());
        return ResponseEntity.ok(gradeService.cancel(teamId, userId, Target.replay(replayId)));
    }

    @DeleteMapping("/matches/{matchId}")
    @Operation(summary = "Cancel a Bo3 set's unfinished grade", description = "Owner only.",
            security = @SecurityRequirement(name = "bearerAuth"))
    public ResponseEntity<GradeDTO.GradeView> cancelMatch(@PathVariable Long teamId, @PathVariable Long matchId,
                                                          Authentication authentication) {
        Long userId = userDetailsService.getUserIdByUsername(authentication.getName());
        return ResponseEntity.ok(gradeService.cancel(teamId, userId, Target.match(matchId)));
    }
}
