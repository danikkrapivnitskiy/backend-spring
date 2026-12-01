package archfixtures.task.service;

import archfixtures.task.api.LeakyController;
import org.springframework.http.ResponseEntity;

public class WebAwareService {
    ResponseEntity<String> webType;
    LeakyController reverseDependencyOnApi;
}
