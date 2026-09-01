/**
 * Unit-test setup. jsdom has no canvas, so every chart the tests render made it print
 * "HTMLCanvasElement's getContext() method is not implemented" - around twenty lines per
 * run, between the results. Answering null is what jsdom does after the warning anyway, and
 * chart.js draws nothing either way, so the tests behave the same and say less.
 */
HTMLCanvasElement.prototype.getContext = () => null;
