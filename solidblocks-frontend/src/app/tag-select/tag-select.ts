import {
  Component,
  ElementRef,
  HostListener,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';
import { ControlValueAccessor } from '@angular/forms';
import { DropdownChoice, ErrorMessageResponse } from '../api';
import { bindControlValidity } from '../forms/control-validity';

let nextId = 0;

/**
 * Multi-select control rendered as removable tags plus a dropdown of checkable
 * choices. Its value is the list of selected choice `name`s, kept in the
 * choices' declared order; tags and checkboxes show the choice `label`. Used for
 * a choice option whose `display` is `tag`.
 */
@Component({
  selector: 'app-tag-select',
  imports: [],
  templateUrl: './tag-select.html',
  styleUrl: './tag-select.css',
})
export class TagSelect implements ControlValueAccessor {
  private readonly host = inject(ElementRef<HTMLElement>);

  /** True when the bound control is invalid and has been touched. */
  protected readonly controlError = bindControlValidity(this);

  readonly label = input('');
  /** The error `field` name this control binds to. */
  readonly field = input.required<string>();
  readonly choices = input<DropdownChoice[]>([]);
  readonly required = input(false);
  readonly errors = input<ErrorMessageResponse[]>([]);

  protected readonly id = `app-tag-select-${nextId++}`;
  protected readonly selected = signal<string[]>([]);
  protected readonly open = signal(false);
  protected readonly disabled = signal(false);

  /** Errors from the response whose `field` matches this control. */
  protected readonly fieldErrors = computed(() =>
    this.errors().filter((error) => error.field === this.field()),
  );

  /** Selected choices in declared order, for rendering the tags. */
  protected readonly selectedChoices = computed(() =>
    this.choices().filter((choice) => this.selected().includes(choice.name)),
  );

  protected toggleOpen(): void {
    if (!this.disabled()) {
      this.open.update((open) => !open);
    }
  }

  protected isChecked(name: string): boolean {
    return this.selected().includes(name);
  }

  protected toggle(name: string): void {
    const picked = new Set(this.selected());
    if (picked.has(name)) {
      picked.delete(name);
    } else {
      picked.add(name);
    }
    const next = this.choices()
      .map((choice) => choice.name)
      .filter((value) => picked.has(value));
    this.selected.set(next);
    this.onChange(next);
    this.onTouched();
  }

  protected remove(name: string): void {
    this.toggle(name);
  }

  @HostListener('document:click', ['$event'])
  protected onDocumentClick(event: MouseEvent): void {
    if (this.open() && !this.host.nativeElement.contains(event.target as Node)) {
      this.open.set(false);
      // closing by clicking away counts as leaving the control
      this.onTouched();
    }
  }

  private onChange: (value: string[]) => void = () => {};
  protected onTouched: () => void = () => {};

  writeValue(value: string[] | null): void {
    this.selected.set(Array.isArray(value) ? value : []);
  }

  registerOnChange(fn: (value: string[]) => void): void {
    this.onChange = fn;
  }

  registerOnTouched(fn: () => void): void {
    this.onTouched = fn;
  }

  setDisabledState(isDisabled: boolean): void {
    this.disabled.set(isDisabled);
  }
}
