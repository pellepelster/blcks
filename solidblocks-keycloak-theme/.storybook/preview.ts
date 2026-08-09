import { type Preview } from '@analogjs/storybook-angular';

// Load the same global stylesheet as the app (imports Bootstrap) so stories
// render with our Bootstrap-themed template instead of unstyled HTML.
import '../src/styles.css';

const preview: Preview = {
    parameters: {
        controls: {
            matchers: {
                color: /(background|color)$/i,
                date: /Date$/i
            }
        }
    }
};

export default preview;
