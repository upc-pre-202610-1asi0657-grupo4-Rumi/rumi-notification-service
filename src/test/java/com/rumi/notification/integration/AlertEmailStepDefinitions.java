package com.rumi.notification.integration;

import com.rumi.notification.application.AlertContactApplicationService;
import com.rumi.notification.application.ApplyAlertContactCommand;
import com.rumi.notification.domain.model.AlertDispatch;
import com.rumi.notification.domain.model.DispatchStatus;
import com.rumi.notification.domain.repository.AlertDispatchRepository;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The contacts arrive as AlertContactChanged would deliver them; the scheduled dispatcher of the service sends the
 * emails with the fake provider (the default), so the scenario waits for the dispatches to be SENT.
 */
public class AlertEmailStepDefinitions {

    @Autowired
    private AlertStepDefinitions alerts;

    @Autowired
    private AlertContactApplicationService contacts;

    @Autowired
    private AlertDispatchRepository dispatches;

    private Set<UUID> members;

    @Given("the members {string} and {string} get the alerts of the building")
    public void theMembersGetTheAlerts(String firstEmail, String secondEmail) {
        members = Set.of(UUID.randomUUID(), UUID.randomUUID());
        List<String> emails = List.of(firstEmail, secondEmail);
        int index = 0;
        for (UUID member : members) {
            contacts.apply(new ApplyAlertContactCommand(UUID.randomUUID(), member, List.of(alerts.buildingId()),
                    emails.get(index++), List.of(), Instant.now()));
        }
    }

    @Then("each member gets one alert email")
    public void eachMemberGetsOneEmail() throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        List<AlertDispatch> sent = List.of();
        while (System.nanoTime() < deadline) {
            sent = dispatches.findByAlertId(alerts.alertId());
            if (sent.size() == 2 && sent.stream().allMatch(d -> d.getStatus() == DispatchStatus.SENT)) {
                break;
            }
            Thread.sleep(100);
        }
        assertThat(sent).hasSize(2).allSatisfy(d -> assertThat(d.getStatus()).isEqualTo(DispatchStatus.SENT));
        assertThat(sent.stream().map(AlertDispatch::getUserId).collect(Collectors.toSet())).isEqualTo(members);
    }

    @Then("no alert email is planned")
    public void noAlertEmailIsPlanned() {
        assertThat(dispatches.findByAlertId(alerts.alertId())).isEmpty();
    }
}
