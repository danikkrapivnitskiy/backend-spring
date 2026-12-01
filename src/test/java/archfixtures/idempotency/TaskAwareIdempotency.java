package archfixtures.idempotency;

import archfixtures.task.service.PageAwareService;

/** Deliberate violation: the idempotency component must not know about tasks. */
public class TaskAwareIdempotency {
    PageAwareService taskDependency;
}
