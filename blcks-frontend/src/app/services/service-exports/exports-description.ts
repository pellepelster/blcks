import { type Messages } from '../../i18n';

/**
 * What each service type says its archive holds. The sentence belongs to the type, not to the
 * page that shows it - a service's tab and a deployment's tab say the same words about the same
 * archive. A type that is not listed falls back to the generic sentence.
 */
const DESCRIPTIONS: Record<string, (messages: Messages) => string> = {
  'postgresql-standalone': (messages) => messages.postgresql.exports.description,
  'java-spring': (messages) => messages.javaSpring.exports.description,
  pages: (messages) => messages.pages.exports.description,
};

export function exportsDescription(messages: Messages, type: string | undefined): string {
  return (
    (type ? DESCRIPTIONS[type] : undefined)?.(messages) ??
    messages.deployments.view.exports.description
  );
}
