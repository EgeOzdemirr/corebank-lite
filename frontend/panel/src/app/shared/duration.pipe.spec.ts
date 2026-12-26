import { DurationPipe } from './duration.pipe';

describe('DurationPipe', () => {
  it.each([
    [59, '0 min'],
    [720, '12 min'],
    [21600, '6 h 0 min'],
    [86400, '1 d 0 h'],
    [273599, '3 d 3 h'],
  ])('shows %i seconds as %s', (seconds, shown) => {
    expect(new DurationPipe().transform(seconds)).toBe(shown);
  });
});
