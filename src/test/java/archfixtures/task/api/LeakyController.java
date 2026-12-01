package archfixtures.task.api;

import archfixtures.task.repository.ThrowingRepository;

public class LeakyController {
    ThrowingRepository skipsTheServiceLayer;
}
