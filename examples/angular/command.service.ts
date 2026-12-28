import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import type { Observable } from 'rxjs';
import { commandPath, commandType } from './generated/commands';
import type { command as Command, results as Results, retryPolicy as RetryPolicy } from './generated/commands';

type Options = { correlationId?: string };
type Result<C extends Command> = Results[C[typeof commandType]];
type Arguments = {
    disabled: [options?: Options];
    optional: [options?: Options & { idempotencyKey?: string }];
    required: [options: Options & { idempotencyKey: string }];
};

@Injectable({ providedIn: 'root' })
export class CommandService {
    private readonly http = inject(HttpClient);

    execute<C extends Command>(cmd: C, ...[options]: Arguments[RetryPolicy]): Observable<Result<C>> {
        const { correlationId, idempotencyKey }: Options & { idempotencyKey?: string } = options ?? {};

        return this.http.post<Result<C>>(commandPath, {
            type: cmd[commandType],
            data: cmd,
            idempotencyId: idempotencyKey
        }, {
            headers: {
                Accept: 'application/json',
                ...(correlationId ? { 'Correlation-Id': correlationId } : {})
            }
        });
    }
}
