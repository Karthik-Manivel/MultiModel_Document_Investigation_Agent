package com.documind.controller;

import java.util.List;

import com.documind.model.investigation.Investigation;
import com.documind.model.request.InvestigationRequest;
import com.documind.model.response.ExecutionTraceResponse;
import com.documind.model.response.InvestigationResponse;
import com.documind.model.response.InvestigationSummary;
import com.documind.service.InvestigationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/investigations")
@Tag(name = "Investigations", description = "Run multi-agent investigations and inspect their execution traces")
public class InvestigationController {

	private final InvestigationService investigationService;

	public InvestigationController(InvestigationService investigationService) {
		this.investigationService = investigationService;
	}

	@Operation(summary = "Start an investigation (synchronous)",
			description = "Runs Planner → Researcher → Analyst → Report Generator and returns the evidence-backed "
					+ "report. If an agent fails, an error response with investigationId and failedAgent is returned; "
					+ "the trace stays available at /api/investigations/{id}/trace.")
	@PostMapping
	public InvestigationResponse investigate(@Valid @RequestBody InvestigationRequest request) {
		return InvestigationResponse.from(investigationService.investigate(request));
	}

	@Operation(summary = "List investigations (most recent first)")
	@GetMapping
	public List<InvestigationSummary> list() {
		return investigationService.list().stream().map(InvestigationSummary::from).toList();
	}

	@Operation(summary = "Get an investigation with its report")
	@GetMapping("/{investigationId}")
	public InvestigationResponse get(@PathVariable String investigationId) {
		return InvestigationResponse.from(investigationService.get(investigationId));
	}

	@Operation(summary = "Get the agent execution trace of an investigation")
	@GetMapping("/{investigationId}/trace")
	public ExecutionTraceResponse trace(@PathVariable String investigationId) {
		Investigation investigation = investigationService.get(investigationId);
		return ExecutionTraceResponse.from(investigation);
	}

}
