package com.nexus.rinde.iam.application.internal.commandservices;

import com.nexus.rinde.iam.application.internal.TokenValidityProperties;
import com.nexus.rinde.iam.domain.model.aggregates.User;
import com.nexus.rinde.iam.domain.model.commands.ChangeCurrentUserPasswordCommand;
import com.nexus.rinde.iam.domain.model.commands.InviteUserCommand;
import com.nexus.rinde.iam.domain.model.commands.UpdateCurrentUserProfileCommand;
import com.nexus.rinde.iam.domain.model.commands.UpdateUserCommand;
import com.nexus.rinde.iam.domain.model.valueobjects.Email;
import com.nexus.rinde.iam.domain.model.valueobjects.PasswordHash;
import com.nexus.rinde.iam.domain.model.valueobjects.TenantId;
import com.nexus.rinde.iam.domain.model.valueobjects.UserId;
import com.nexus.rinde.iam.domain.services.UserCommandService;
import com.nexus.rinde.iam.infrastructure.persistence.jpa.repositories.UserRepository;
import com.nexus.rinde.shared.domain.exceptions.BusinessRuleException;
import com.nexus.rinde.shared.domain.exceptions.ConflictException;
import com.nexus.rinde.shared.domain.exceptions.ResourceNotFoundException;
import java.time.Clock;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Invita, cambia el rol y deshabilita usuarios de la empresa del administrador, y gestiona el
 * perfil y la contraseña del usuario autenticado.
 */
@Service
public class UserCommandServiceImpl implements UserCommandService {

  private static final String EMAIL_TAKEN = "Ya existe un usuario registrado con ese correo.";

  private final UserRepository userRepository;
  private final PasswordEncoder passwordEncoder;
  private final TokenValidityProperties tokenValidity;
  private final Clock clock;

  public UserCommandServiceImpl(
      UserRepository userRepository,
      PasswordEncoder passwordEncoder,
      TokenValidityProperties tokenValidity,
      Clock clock) {
    this.userRepository = userRepository;
    this.passwordEncoder = passwordEncoder;
    this.tokenValidity = tokenValidity;
    this.clock = clock;
  }

  @Override
  @Transactional
  public User handle(InviteUserCommand command) {
    Email email = new Email(command.email());
    if (userRepository.existsByEmail(email)) {
      throw new ConflictException(EMAIL_TAKEN);
    }
    User user = new User(command.tenantId(), command.fullName(), email, command.role());
    user.invite(tokenValidity.invitationValidity(), clock.instant());
    try {
      return userRepository.saveAndFlush(user);
    } catch (DataIntegrityViolationException ex) {
      // Dos invitaciones simultáneas pueden pasar la validación previa; la base garantiza la
      // unicidad.
      throw new ConflictException(EMAIL_TAKEN);
    }
  }

  @Override
  @Transactional
  public User handle(UpdateUserCommand command) {
    if (command.role() == null && !command.disable()) {
      throw new BusinessRuleException("Indique el nuevo rol o que el usuario debe deshabilitarse.");
    }
    User user =
        userRepository
            .findById(command.userId().value())
            .filter(found -> found.belongsTo(command.tenantId()))
            .orElseThrow(() -> new ResourceNotFoundException("El usuario no existe."));
    if (command.role() != null) {
      user.changeRole(command.role());
    }
    if (command.disable()) {
      user.disable();
    }
    return userRepository.save(user);
  }

  @Override
  @Transactional
  public User handle(UpdateCurrentUserProfileCommand command) {
    User user = findCurrentUser(command.tenantId(), command.userId());
    user.updateProfile(command.fullName());
    return userRepository.save(user);
  }

  @Override
  @Transactional
  public void handle(ChangeCurrentUserPasswordCommand command) {
    User user = findCurrentUser(command.tenantId(), command.userId());
    if (command.currentPassword() == null || command.currentPassword().isBlank()) {
      throw new BusinessRuleException("La contraseña actual es obligatoria.");
    }
    if (command.newPassword() == null
        || command.newPassword().isBlank()
        || command.newPassword().length() < 8
        || command.newPassword().length() > 72) {
      throw new BusinessRuleException("La contraseña debe tener entre 8 y 72 caracteres.");
    }
    if (user.getPasswordHash() == null
        || !passwordEncoder.matches(command.currentPassword(), user.getPasswordHash().value())) {
      throw new BusinessRuleException("La contraseña actual no es correcta.");
    }
    if (passwordEncoder.matches(command.newPassword(), user.getPasswordHash().value())) {
      throw new BusinessRuleException("La nueva contraseña debe ser distinta de la actual.");
    }
    user.changePassword(new PasswordHash(passwordEncoder.encode(command.newPassword())));
    userRepository.save(user);
  }

  private User findCurrentUser(TenantId tenantId, UserId userId) {
    return userRepository
        .findById(userId.value())
        .filter(found -> found.belongsTo(tenantId))
        .orElseThrow(() -> new ResourceNotFoundException("El usuario ya no existe."));
  }
}
