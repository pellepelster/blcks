import '@angular/compiler';
import { bootstrapApplication } from '@angular/platform-browser';
import { appConfig } from './app.config';
import { bootstrapKcApplication } from './kc.gen';

(async () => {
    if (window.kcContext === undefined) {
        const { NoContextComponent } = await import('./no-context.component');

        bootstrapApplication(NoContextComponent, appConfig);

        return;
    }

    bootstrapKcApplication({
        kcContext: window.kcContext,
        bootstrapApplication: ({ KcRootComponent, kcProvider }) =>
            bootstrapApplication(KcRootComponent, {
                ...appConfig,
                providers: [...appConfig.providers, kcProvider]
            })
    });
})();
