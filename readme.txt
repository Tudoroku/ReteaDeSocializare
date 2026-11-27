LABORATOR 6 - MAP
Retea de socializare - Paginare SQL

1. SCOP

Laboratorul 6 extinde implementarea laboratorului 5 prin paginarea listei utilizatorilor si a prietenilor unui utilizator.

Functionalitatile anterioare si modurile de persistenta MEMORY, FILE si DATABASE sunt pastrate. Paginarea este disponibila exclusiv in modul DATABASE.

2. ARHITECTURA

In pachetul util.paging au fost introduse:

Pageable - contine indexul paginii si dimensiunea acesteia. Valideaza parametrii si calculeaza offset-ul folosind tipul long.

Page<E> - contine elementele paginii si numarul total de elemente. Lista returnata este nemodificabila structural.

Interfete noi:

PagingRepository<ID, E> - extinde Repository si declara metoda findAllOnPage.

UserPagingRepository - combina UserRepository cu PagingRepository.

FriendshipPagingRepository - declara metoda findFriendsOnPage.

Service-urile depind de interfete, nu de implementarile concrete. Sunt respectate principiile DIP si ISP, fara modificarea repository-urilor MEMORY si FILE.

3. PAGINAREA SQL

UserDbRepository foloseste ORDER BY id, LIMIT si OFFSET pentru recuperarea utilizatorilor.

FriendshipDbRepository foloseste JOIN cu tabelul users si CASE WHEN pentru identificarea celuilalt utilizator din fiecare prietenie, indiferent de pozitia acestuia in id1 sau id2.

Paginarea se realizeaza integral in PostgreSQL, nu prin filtrarea rezultatelor in Java.

Numarul total de elemente este obtinut prin COUNT(*), pe aceeasi conexiune JDBC. Interogarile folosesc o tranzactie read-only cu nivelul de izolare REPEATABLE_READ, pentru consistenta dintre pagina si total.

Resursele JDBC sunt gestionate prin try-with-resources, iar exceptiile SQLException sunt incapsulate in RepositoryException.

4. CONFIGURARE

Paginarea se configureaza in config.properties:

repository.type=DATABASE

page.size=10

Dimensiunea paginii trebuie sa fie un numar intreg strict pozitiv. Numerotarea interna incepe de la 0, iar afisarea in consola de la 1.

Fisierul config.properties ramane exclus din Git pentru protejarea datelor de autentificare.

5. INTERFATA UTILIZATOR

Comenzi noi:

7 - List users

8 - List friends of a user

N - Next page

P - Previous page

Q - Back to main menu

Logica de navigare este reutilizata prin Function<Pageable, Page<User>>, folosind expresii lambda si referinte la metode.

Numarul total de pagini este recalculat la fiecare cerere. Sunt tratate paginile goale, limitele navigarii si modificarile numarului de elemente.

6. TESTARE

Proiectul foloseste Java 27, Gradle, JUnit 5 si PostgreSQL.

Rulare:

.\gradlew.bat run --console=plain

Testare:

.\gradlew.bat clean test --console=plain

Rezultatele testarii din 27.11.2026:

113 teste independente de baza de date.

14 teste de integrare pentru utilizatori.

12 teste de integrare pentru prietenii.

Total: 139 teste trecute, 0 esuate, 0 ignorate.

Au fost verificate validarea parametrilor, ordonarea rezultatelor, paginile incomplete, paginile inexistente, utilizatorii fara prieteni si actualizarea totalului dupa adaugari si stergeri.

Testele JDBC folosesc o baza de date separata de cea a aplicatiei.