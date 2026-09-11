import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { EnvironmentScope } from './environment-scope';
import { ServiceEnvironment, ServiceEnvironmentChoice } from '../service-environments';

const NOT_DEPLOYED = 'This service is not deployed anywhere.';

function environment(id: string, name: string, deployed = true): ServiceEnvironment {
  return { deploymentId: `dep-${id}`, environmentId: id, environmentName: name, deployed };
}

@Component({
  imports: [EnvironmentScope],
  template: `
    <blcks-environment-scope
      [choice]="choice"
      [notDeployedText]="text"
      [hasControls]="hasControls()"
      [keepsContent]="keepsContent()"
      (environmentChange)="moved.set($event)"
    >
      <button scopeControls type="button" class="own-control">Refresh</button>
      <p class="content">The tab's own content.</p>
    </blcks-environment-scope>
  `,
})
class Host {
  readonly choice = new ServiceEnvironmentChoice();
  readonly text = NOT_DEPLOYED;
  readonly hasControls = signal(false);
  readonly keepsContent = signal(false);
  readonly moved = signal<string | null>(null);
}

describe('EnvironmentScope', () => {
  function render() {
    TestBed.configureTestingModule({ imports: [Host] });
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    return fixture;
  }

  function element(fixture: ReturnType<typeof render>): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  it('offers the picker and the content once the environments are in', () => {
    const fixture = render();
    fixture.componentInstance.choice.set([environment('env-1', 'default')]);
    fixture.detectChanges();

    const el = element(fixture);
    // a single environment is offered too: a reading that does not name its environment is one
    // the reader has to guess the origin of
    expect(el.querySelector('blcks-environment-picker')).not.toBeNull();
    expect(el.querySelector('.content')).not.toBeNull();
    expect(el.textContent).not.toContain(NOT_DEPLOYED);
  });

  it('says so and shows nothing else where the service runs nowhere', () => {
    const fixture = render();
    fixture.componentInstance.choice.set([]);
    fixture.detectChanges();

    const el = element(fixture);
    expect(el.textContent).toContain(NOT_DEPLOYED);
    expect(el.querySelector('blcks-environment-picker')).toBeNull();
    expect(el.querySelector('.content')).toBeNull();
  });

  // a page carries every environment of the tenant, deployed or not, so an entry is not a rollout
  it('says so where no environment on the list is deployed', () => {
    const fixture = render();
    fixture.componentInstance.choice.set([environment('env-1', 'default', false)]);
    fixture.detectChanges();

    expect(element(fixture).textContent).toContain(NOT_DEPLOYED);
  });

  it('keeps the content beneath the sentence where the tab holds something either way', () => {
    const fixture = render();
    fixture.componentInstance.keepsContent.set(true);
    fixture.componentInstance.choice.set([]);
    fixture.detectChanges();

    const el = element(fixture);
    expect(el.textContent).toContain(NOT_DEPLOYED);
    expect(el.querySelector('.content')).not.toBeNull();
  });

  /** A read that did not answer says nothing about where the service runs. */
  it('does not read a failed environments read as deployed nowhere', () => {
    const fixture = render();
    fixture.componentInstance.choice.failed.set(true);
    fixture.componentInstance.choice.loaded.set(true);
    fixture.detectChanges();

    const el = element(fixture);
    expect(el.textContent).not.toContain(NOT_DEPLOYED);
    expect(el.querySelector('.content')).not.toBeNull();
  });

  it('shows the content alone where the host named the environment', () => {
    const fixture = render();
    fixture.componentInstance.choice.fix('env-1');
    fixture.detectChanges();

    const el = element(fixture);
    expect(el.querySelector('blcks-environment-picker')).toBeNull();
    expect(el.querySelector('.content')).not.toBeNull();
    expect(el.textContent).not.toContain(NOT_DEPLOYED);
  });

  it('holds the tab own control in the same row as the picker', () => {
    const fixture = render();
    fixture.componentInstance.choice.set([environment('env-1', 'default')]);
    fixture.detectChanges();

    const row = element(fixture).querySelector('.d-flex');
    expect(row?.querySelector('blcks-environment-picker')).not.toBeNull();
    expect(row?.querySelector('.own-control')).not.toBeNull();
  });

  // a deployment names its environment, so the row holds the tab's own control alone
  it('keeps the row for a host that named its environment but has controls', () => {
    const fixture = render();
    fixture.componentInstance.hasControls.set(true);
    fixture.componentInstance.choice.fix('env-1');
    fixture.detectChanges();

    expect(element(fixture).querySelector('.d-flex .own-control')).not.toBeNull();
  });

  it('reports the environment the reader moved to, and moves the choice with it', () => {
    const fixture = render();
    fixture.componentInstance.choice.set([
      environment('env-1', 'default'),
      environment('env-2', 'staging'),
    ]);
    fixture.detectChanges();

    const select = element(fixture).querySelector('select') as HTMLSelectElement;
    select.value = 'env-2';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();

    expect(fixture.componentInstance.moved()).toBe('env-2');
    expect(fixture.componentInstance.choice.selected()).toBe('env-2');
  });
});
