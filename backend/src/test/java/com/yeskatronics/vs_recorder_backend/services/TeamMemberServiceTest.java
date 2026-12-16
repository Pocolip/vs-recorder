package com.yeskatronics.vs_recorder_backend.services;

import com.yeskatronics.vs_recorder_backend.entities.Team;
import com.yeskatronics.vs_recorder_backend.entities.TeamMember;
import com.yeskatronics.vs_recorder_backend.entities.User;
import com.yeskatronics.vs_recorder_backend.repositories.TeamRepository;
import com.yeskatronics.vs_recorder_backend.repositories.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
@Transactional
class TeamMemberServiceTest {

    @Autowired
    private TeamMemberService teamMemberService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private EntityManager entityManager;

    /** Several calcs pasted as one entry: past the 255 characters of an untyped string column. */
    private static final String LONG_CALC = String.join(" ",
            "-32+ Atk Sneasler Close Combat vs. 30 HP / 8 Def Archaludon: 170-204 (87.1 - 104.6%) -- 18.8% chance to OHKO",
            "-20+ Atk Sneasler Close Combat vs. 30 HP / 8 Def Archaludon: 162-192 (83 - 98.4%) -- guaranteed 2HKO",
            "-32+ Atk Life Orb Garchomp Earthquake vs. 30 HP / 8 Def Archaludon: 187-221 (95.8 - 113.3%) -- 81.3% chance to OHKO",
            "-32 Atk Life Orb Garchomp Earthquake vs. 30 HP / 8 Def Archaludon: 172-203 (88.2 - 104.1%) -- 25% chance to OHKO");

    @Test
    void savesACalcLongerThan255Characters() {
        User user = new User();
        user.setUsername("calcuser");
        user.setEmail("calc@example.com");
        user.setPasswordHash("hashed_password");
        user = userRepository.save(user);

        Team team = new Team();
        team.setName("Calc team");
        team.setPokepaste("https://pokepast.es/test");
        team.setRegulation("Reg M-C");
        team.setUser(user);
        team = teamRepository.save(team);

        TeamMember member = new TeamMember();
        member.setPokemonName("Archaludon");
        member.setSlot(1);
        member = teamMemberService.createTeamMember(member, team.getId());

        TeamMember updates = new TeamMember();
        updates.setCalcs(new ArrayList<>(List.of(LONG_CALC)));
        teamMemberService.updateTeamMember(member.getId(), updates);

        // Write to the database and read back, so the column's length is what's tested.
        entityManager.flush();
        entityManager.clear();

        TeamMember saved = teamMemberService.getTeamMemberById(member.getId()).orElseThrow();
        assertEquals(List.of(LONG_CALC), saved.getCalcs());
    }
}
