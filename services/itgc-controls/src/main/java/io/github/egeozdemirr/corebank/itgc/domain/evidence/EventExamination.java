package io.github.egeozdemirr.corebank.itgc.domain.evidence;

import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Population;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** What a control over events saw: the events it tested, each with its time, and those nobody could test. */
public final class EventExamination {

    private EventExamination() {
    }

    public static Examination of(List<TestedEvent> tested, List<Finding> findings, List<UntestedEvents> untested) {
        List<ExaminedItem> items = Stream.concat(tested.stream().map(TestedEvent::item),
                untested.stream().map(UntestedEvents::asItem)).toList();
        Map<Subject, Instant> times = Stream.concat(
                        tested.stream().map(event -> Map.entry(event.item().subject(), event.happenedAt())),
                        untested.stream().map(events -> Map.entry(events.subject(), events.at())))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        return new Examination(new Population(items, times), Stream.concat(findings.stream(),
                untested.stream().map(UntestedEvents::asFinding)).toList());
    }

    /** One item of the population and when it happened. */
    public record TestedEvent(ExaminedItem item, Instant happenedAt) { }
}
