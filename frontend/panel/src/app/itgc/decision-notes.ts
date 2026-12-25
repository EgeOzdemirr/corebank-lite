import { Params } from '@angular/router';
import { ExaminedItem } from './control';

/** How ITGC-DAT-01 names the records it tests. */
const RETAINED_CASE = 'CASE_RECORD:';
const RETAINED_DISMISSAL = 'DISMISSAL_RECORD:';

/** Which decision of the monitoring an item is about, as the notes page's address names it; most are about none. */
export function decisionOf(item: ExaminedItem): Params | undefined {
  if (item.subjectId.startsWith(RETAINED_CASE)) {
    return { case: item.subjectId.slice(RETAINED_CASE.length) };
  }
  if (item.subjectId.startsWith(RETAINED_DISMISSAL)) {
    return { alert: item.subjectId.slice(RETAINED_DISMISSAL.length) };
  }
  const caseId = item.facts['caseId'];
  return caseId === undefined ? undefined : { case: caseId };
}
