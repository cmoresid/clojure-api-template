(ns com.example.note.interface-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [com.example.note.interface :as note]
            [com.example.test-support.interface :as ts]
            [com.example.user.interface :as user]))

(use-fixtures :once ts/with-test-db)
(use-fixtures :each ts/truncate!)

(defn- user-id!
  [email]
  (:id (user/create-user! (ts/db) {:email email :password-hash "x"})))

(deftest crud-test
  (let [db (ts/db)
        ada (user-id! "ada@example.com")
        bob (user-id! "bob@example.com")
        {:keys [id] :as created} (note/create-note! db ada {:title "Hello"})]
    (is (= {:title "Hello" :body ""} (select-keys created [:title :body])))

    (testing "notes are only visible to their owner"
      (is (= created (note/find-note db ada id)))
      (is (nil? (note/find-note db bob id))))

    (testing "updates apply only the given fields, and only for the owner"
      (is (= {:title "Hello" :body "World"} (select-keys (note/update-note! db ada id {:body "World"}) [:title :body])))
      (is (nil? (note/update-note! db bob id {:title "Hacked"})))
      (is (= "Hello" (:title (note/update-note! db ada id {})))))

    (testing "deletes"
      (is (false? (note/delete-note! db bob id)))
      (is (true? (note/delete-note! db ada id)))
      (is (nil? (note/find-note db ada id))))))

(deftest list-notes-test
  (let [db  (ts/db)
        ada (user-id! "ada@example.com")]
    (doseq [i (range 5)]
      (note/create-note! db ada {:title (str "note " i)}))
    (note/create-note! db (user-id! "bob@example.com") {:title "not ada's"})
    (let [page-1 (note/list-notes db ada {:limit 2})
          page-2 (note/list-notes db ada {:limit 2 :before (:next-cursor page-1)})
          page-3 (note/list-notes db ada {:limit 2 :before (:next-cursor page-2)})]
      (is (= ["note 4" "note 3"] (map :title (:items page-1))))
      (is (= ["note 2" "note 1"] (map :title (:items page-2))))
      (is (= ["note 0"] (map :title (:items page-3))))
      (is (nil? (:next-cursor page-3))))))
