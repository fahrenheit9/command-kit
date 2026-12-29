import type { HttpErrorResponse } from '@angular/common/http';

export function validationMessage(response: HttpErrorResponse): string {
    if (response.status === 400) {
        const problem = response.error;
        if (problem?.code === 'user_exists') {
            return 'This user already exists.';
        }
        if (Array.isArray(problem?.errors) && problem.errors.some(
            (item: unknown) => typeof item === 'object' && item !== null &&
                'field' in item && item.field === 'name' &&
                'code' in item && item.code === 'NotBlank'
        )) {
            return 'Enter a name.';
        }
    }
    return 'Could not submit the command.';
}
