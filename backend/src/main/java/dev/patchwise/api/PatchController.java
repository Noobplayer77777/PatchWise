package dev.patchwise.api;

import dev.patchwise.common.PayloadLimitExceededException;
import dev.patchwise.diagnosis.provider.ProviderUnavailableException;
import dev.patchwise.diagnosis.service.DiagnosisNotFoundException;
import dev.patchwise.patch.service.AmbiguousBaseException;
import dev.patchwise.patch.service.InvalidPatchException;
import dev.patchwise.patch.service.PatchNotFoundException;
import dev.patchwise.patch.service.PatchProposalService;
import dev.patchwise.patch.service.PatchProposalService.GeneratePatchCommand;
import dev.patchwise.patch.service.PatchProposalService.PatchProposalView;
import dev.patchwise.patch.service.PatchVerificationService;
import dev.patchwise.patch.service.PatchVerificationService.VerifyPatchCommand;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "http://localhost:5173")
public class PatchController {

    private final PatchProposalService proposalService;
    private final PatchVerificationService verificationService;

    public PatchController(
            PatchProposalService proposalService,
            PatchVerificationService verificationService) {
        this.proposalService = proposalService;
        this.verificationService = verificationService;
    }

    @PostMapping("/diagnoses/{id}/patches")
    public PatchProposalView generatePatch(
            @PathVariable Long id,
            @RequestBody(required = false) GeneratePatchRequest request) {
        if (request != null && request.customPatchText() != null && request.customPatchText().length() > 100_000) {
            throw new PayloadLimitExceededException("customPatchText exceeds maximum allowed length of 100000 characters");
        }
        GeneratePatchCommand command = new GeneratePatchCommand(
                request != null ? request.provider() : null,
                request != null ? request.customPatchText() : null);
        try {
            return proposalService.generatePatch(id, command);
        } catch (DiagnosisNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        } catch (ProviderUnavailableException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage(), ex);
        } catch (InvalidPatchException | IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        }
    }

    @GetMapping("/patches/{id}")
    public PatchProposalView getPatch(@PathVariable Long id) {
        try {
            return proposalService.getPatch(id);
        } catch (PatchNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    @GetMapping(value = "/patches/{id}/diff", produces = MediaType.TEXT_PLAIN_VALUE)
    public String getPatchDiff(@PathVariable Long id) {
        try {
            return proposalService.getPatchDiff(id);
        } catch (PatchNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    @PostMapping("/patches/{id}/verify")
    public PatchProposalView verifyPatch(
            @PathVariable Long id,
            @RequestBody(required = false) VerifyPatchRequest request) {
        VerifyPatchCommand command = new VerifyPatchCommand(
                request != null && Boolean.TRUE.equals(request.runFullSuite()),
                request != null && Boolean.TRUE.equals(request.skipTests()));
        try {
            return verificationService.verifyPatch(id, command);
        } catch (PatchNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        } catch (AmbiguousBaseException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, ex.getMessage(), ex);
        } catch (InvalidPatchException | IllegalArgumentException | IllegalStateException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to verify patch", ex);
        }
    }

    @PostMapping("/patches/{id}/reject")
    public PatchProposalView rejectPatch(@PathVariable Long id) {
        try {
            return proposalService.rejectPatch(id);
        } catch (PatchNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    @PostMapping("/patches/{id}/approve")
    public PatchProposalView approvePatch(@PathVariable Long id) {
        try {
            return proposalService.approvePatchManually(id);
        } catch (PatchNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        } catch (IllegalStateException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        }
    }

    public record GeneratePatchRequest(
            String provider,
            String customPatchText) {
    }

    public record VerifyPatchRequest(
            Boolean runFullSuite,
            Boolean skipTests) {
    }
}
