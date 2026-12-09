import { AbstractControl, ValidationErrors } from '@angular/forms';

/** `Validators.required` accepts "   ". The backend uses @NotBlank, so the form must reject whitespace-only too. */
export function notBlank(control: AbstractControl): ValidationErrors | null {
  const value = control.value;
  return typeof value === 'string' && value.trim().length === 0 ? { blank: true } : null;
}
