package archfixtures.task.repository;

import com.example.tasks.exception.TaskNotFoundException;
import java.util.UUID;

public class ThrowingRepository {
    void find(UUID id) {
        throw new TaskNotFoundException(id);
    }
}
